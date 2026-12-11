package com.example.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.example.data.model.PaperSize
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ScanFilterMode(val label: String) {
    ORIGINAL("Original Colour"),
    MAGIC_ENHANCE("Enhanced Colour"),
    GRAYSCALE("Grayscale"),
    BLACK_AND_WHITE("Crisp B&W")
}

data class PhotoEditConfig(
    val rotationDegrees: Int = 0,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val brightness: Float = 0f,      // -100..100
    val contrast: Float = 1f,        // 0.5..2.0
    val saturation: Float = 1f,      // 0..2.0
    val autoEnhance: Boolean = false,
    val replaceBackground: Boolean = false,
    val backgroundColor: Int = Color.WHITE,
    val bgTolerance: Int = 46,
    val borderWidthPx: Int = 0,
    val borderColor: Int = Color.WHITE,
    val targetWidthCm: Float? = null,
    val targetHeightCm: Float? = null
)

data class PassportTemplate(
    val id: String,
    val label: String,
    val widthMm: Float,
    val heightMm: Float
)

val StandardPassportTemplates = listOf(
    PassportTemplate("india_icao", "India / ICAO (35×45 mm)", 35f, 45f),
    PassportTemplate("us_visa", "US / Visa (2×2 in / 51×51 mm)", 51f, 51f),
    PassportTemplate("pan_exam", "PAN / Exam (35×35 mm)", 35f, 35f),
    PassportTemplate("stamp", "Stamp Size (25×30 mm)", 25f, 30f),
    PassportTemplate("custom", "Custom Size", 35f, 45f)
)

data class PhotoSizePreset(
    val id: String,
    val label: String,
    val widthCm: Float?,
    val heightCm: Float?
)

val StandardPhotoSizes = listOf(
    PhotoSizePreset("original", "Original", null, null),
    PhotoSizePreset("3x4cm", "3×4 cm", 3f, 4f),
    PhotoSizePreset("4x6cm", "4×6 cm", 4f, 6f),
    PhotoSizePreset("5x7cm", "5×7 cm", 5f, 7f),
    PhotoSizePreset("6x8cm", "6×8 cm", 6f, 8f),
    PhotoSizePreset("2x2in", "2×2 inch", 5.08f, 5.08f),
    PhotoSizePreset("custom", "Custom", 10f, 15f)
)

object ImageStudioEngine {

    /**
     * Applies crop, rotation, background replacement, color adjustments, resizing, and borders.
     */
    fun applyPhotoEdits(source: Bitmap, config: PhotoEditConfig, maxOutputDim: Int = 1800): Bitmap {
        // 1. Rotate
        val rotated = if (config.rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(config.rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source
        }

        // 2. Crop
        val cl = (config.cropLeft.coerceIn(0f, 0.9f) * rotated.width).roundToInt()
        val ct = (config.cropTop.coerceIn(0f, 0.9f) * rotated.height).roundToInt()
        val cr = (config.cropRight.coerceIn(0.1f, 1f) * rotated.width).roundToInt().coerceAtLeast(cl + 10)
        val cb = (config.cropBottom.coerceIn(0.1f, 1f) * rotated.height).roundToInt().coerceAtLeast(ct + 10)
        val cropped = Bitmap.createBitmap(
            rotated,
            cl.coerceIn(0, rotated.width - 1),
            ct.coerceIn(0, rotated.height - 1),
            (cr - cl).coerceAtMost(rotated.width - cl).coerceAtLeast(1),
            (cb - ct).coerceAtMost(rotated.height - ct).coerceAtLeast(1)
        )
        if (rotated !== source) rotated.recycle()

        // 3. Target resize (if preset cm provided, compute aspect-matched pixels at 300 DPI capped at maxOutputDim)
        val resized = if (config.targetWidthCm != null && config.targetHeightCm != null &&
            config.targetWidthCm > 0f && config.targetHeightCm > 0f
        ) {
            val targetAspect = config.targetWidthCm / config.targetHeightCm
            val targetW = ((config.targetWidthCm / 2.54f) * 300f).roundToInt().coerceIn(200, maxOutputDim)
            val targetH = (targetW / targetAspect).roundToInt().coerceIn(200, maxOutputDim)
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(config.backgroundColor)
            val scale = max(targetW.toFloat() / cropped.width, targetH.toFloat() / cropped.height)
            val dw = cropped.width * scale
            val dh = cropped.height * scale
            val left = (targetW - dw) / 2f
            val top = (targetH - dh) / 2f
            canvas.drawBitmap(cropped, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
            cropped.recycle()
            out
        } else if (max(cropped.width, cropped.height) > maxOutputDim) {
            val scale = maxOutputDim.toFloat() / max(cropped.width, cropped.height)
            val scaled = Bitmap.createScaledBitmap(
                cropped,
                (cropped.width * scale).roundToInt().coerceAtLeast(1),
                (cropped.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
            cropped.recycle()
            scaled
        } else {
            cropped
        }

        // 4. Optional border-flood background replacement (fast & offline!)
        val bgProcessed = if (config.replaceBackground) {
            replaceBackdropFromBorders(resized, config.backgroundColor, config.bgTolerance).also {
                if (it !== resized) resized.recycle()
            }
        } else {
            resized
        }

        // 5. Color adjustments (brightness, contrast, saturation, auto-enhance)
        val effContrast = if (config.autoEnhance) (config.contrast * 1.15f).coerceAtMost(2f) else config.contrast
        val effSat = if (config.autoEnhance) (config.saturation * 1.14f).coerceAtMost(2f) else config.saturation
        val effBright = if (config.autoEnhance) config.brightness + 8f else config.brightness

        val border = config.borderWidthPx.coerceIn(0, 120)
        val finalW = bgProcessed.width + border * 2
        val finalH = bgProcessed.height + border * 2
        val result = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(config.borderColor)

        val cm = ColorMatrix().apply { setSaturation(effSat) }
        val translate = (-0.5f * effContrast + 0.5f) * 255f + effBright
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                effContrast, 0f, 0f, 0f, translate,
                0f, effContrast, 0f, 0f, translate,
                0f, 0f, effContrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(bcMatrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(bgProcessed, border.toFloat(), border.toFloat(), paint)
        bgProcessed.recycle()
        return result
    }

    /**
     * Replaces background pixels connected to image borders whose color is close to the sampled corner backdrop.
     */
    fun replaceBackdropFromBorders(source: Bitmap, replacementColor: Int, tolerance: Int = 46): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // Sample top-left & top-right corners to estimate background color
        val c1 = pixels[min(4, w - 1)]
        val c2 = pixels[max(0, w - 5)]
        val refR = (Color.red(c1) + Color.red(c2)) / 2
        val refG = (Color.green(c1) + Color.green(c2)) / 2
        val refB = (Color.blue(c1) + Color.blue(c2)) / 2

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0

        fun matches(idx: Int): Boolean {
            val c = pixels[idx]
            val dr = abs(Color.red(c) - refR)
            val dg = abs(Color.green(c) - refG)
            val db = abs(Color.blue(c) - refB)
            return (dr + dg + db) / 3 <= tolerance
        }

        fun enqueue(x: Int, y: Int) {
            val idx = y * w + x
            if (!visited[idx] && matches(idx)) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until w) {
            enqueue(x, 0)
            enqueue(x, h - 1)
        }
        for (y in 0 until h) {
            enqueue(0, y)
            enqueue(w - 1, y)
        }

        while (head < tail) {
            val idx = queue[head++]
            pixels[idx] = replacementColor
            val x = idx % w
            val y = idx / w
            if (x > 0) enqueue(x - 1, y)
            if (x + 1 < w) enqueue(x + 1, y)
            if (y > 0) enqueue(x, y - 1)
            if (y + 1 < h) enqueue(x, y + 1)
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Composes a single framed passport photo with zoom/pan/background cleanup, then tiles
     * [photoCount] copies onto an A4 or 4x6 photo sheet at 300 DPI with automatic spacing & cut guides.
     */
    fun composePassportSheet(
        source: Bitmap,
        photoWidthMm: Float,
        photoHeightMm: Float,
        sheetPaper: PaperSize,
        photoCount: Int,
        zoom: Float,
        offsetXFraction: Float,
        offsetYFraction: Float,
        replaceBackground: Boolean,
        backgroundColor: Int,
        dpi: Int = 240
    ): Bitmap {
        val singleW = ((photoWidthMm / 25.4f) * dpi).roundToInt().coerceIn(120, 900)
        val singleH = ((photoHeightMm / 25.4f) * dpi).roundToInt().coerceIn(120, 900)

        // Render cropped/zoomed single passport photo
        val rawSingle = Bitmap.createBitmap(singleW, singleH, Bitmap.Config.ARGB_8888)
        val sc = Canvas(rawSingle)
        sc.drawColor(backgroundColor)

        val baseScale = max(singleW.toFloat() / source.width, singleH.toFloat() / source.height) * zoom.coerceIn(0.8f, 3.0f)
        val dw = source.width * baseScale
        val dh = source.height * baseScale
        val cx = singleW / 2f + offsetXFraction * singleW * 0.5f
        val cy = singleH / 2f + offsetYFraction * singleH * 0.5f
        sc.drawBitmap(source, null, RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f), Paint(Paint.FILTER_BITMAP_FLAG))

        val singlePhoto = if (replaceBackground) {
            replaceBackdropFromBorders(rawSingle, backgroundColor, 48).also {
                if (it !== rawSingle) rawSingle.recycle()
            }
        } else {
            rawSingle
        }

        // Compose printable sheet
        val sheetW = ((sheetPaper.widthMm / 25.4f) * dpi).roundToInt()
        val sheetH = ((sheetPaper.heightMm / 25.4f) * dpi).roundToInt()
        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)

        val marginPx = ((6f / 25.4f) * dpi).roundToInt()
        val gapPx = ((3.5f / 25.4f) * dpi).roundToInt()
        val usableW = sheetW - marginPx * 2
        val usableH = sheetH - marginPx * 2

        val cols = max(1, floor((usableW + gapPx).toFloat() / (singleW + gapPx)).toInt())
        val rows = max(1, floor((usableH + gapPx).toFloat() / (singleH + gapPx)).toInt())
        val maxSlots = cols * rows
        val actualCount = photoCount.coerceIn(1, maxSlots)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 140, 150, 165)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, dpi / 180f)
        }
        val gridTotalW = cols * singleW + (cols - 1) * gapPx
        val startX = (sheetW - gridTotalW) / 2

        var placed = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (placed >= actualCount) break
                val x = startX + c * (singleW + gapPx)
                val y = marginPx + r * (singleH + gapPx)
                canvas.drawBitmap(singlePhoto, x.toFloat(), y.toFloat(), null)
                canvas.drawRect(
                    x.toFloat(),
                    y.toFloat(),
                    (x + singleW).toFloat(),
                    (y + singleH).toFloat(),
                    borderPaint
                )
                placed++
            }
        }
        singlePhoto.recycle()
        return sheet
    }

    /**
     * Estimates document quad corners (normalized 0..1) using luminance boundary projection.
     */
    fun detectDocumentCorners(bitmap: Bitmap): List<Pair<Float, Float>> {
        val sampleW = 160
        val sampleH = max(60, (bitmap.height.toFloat() / bitmap.width * sampleW).roundToInt())
        val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
        val pixels = IntArray(sampleW * sampleH)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        small.recycle()

        val luma = IntArray(sampleW * sampleH) { i ->
            val c = pixels[i]
            ((0.299f * Color.red(c)) + (0.587f * Color.green(c)) + (0.114f * Color.blue(c))).roundToInt()
        }
        val avgLuma = luma.average().toInt()
        val threshold = (avgLuma + 22).coerceIn(110, 220)

        var minX = sampleW
        var maxX = 0
        var minY = sampleH
        var maxY = 0
        var brightCount = 0

        for (y in 4 until sampleH - 4) {
            for (x in 4 until sampleW - 4) {
                if (luma[y * sampleW + x] > threshold) {
                    brightCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        // Fall back to neat 8% inset if image is uniform
        if (brightCount < (sampleW * sampleH) / 16 || maxX - minX < sampleW / 4 || maxY - minY < sampleH / 4) {
            return listOf(0.08f to 0.08f, 0.92f to 0.08f, 0.92f to 0.92f, 0.08f to 0.92f)
        }
        val l = (minX.toFloat() / sampleW).coerceIn(0.02f, 0.35f)
        val r = (maxX.toFloat() / sampleW).coerceIn(0.65f, 0.98f)
        val t = (minY.toFloat() / sampleH).coerceIn(0.02f, 0.35f)
        val b = (maxY.toFloat() / sampleH).coerceIn(0.65f, 0.98f)
        return listOf(l to t, r to t, r to b, l to b)
    }

    /**
     * Applies 4-point homography perspective correction and scan document filter.
     */
    fun warpAndEnhanceDocument(
        source: Bitmap,
        cornersNormalized: List<Pair<Float, Float>>,
        filter: ScanFilterMode,
        rotationDegrees: Int = 0,
        brightness: Float = 0f,
        contrast: Float = 1f
    ): Bitmap {
        val pts = if (cornersNormalized.size == 4) cornersNormalized else listOf(
            0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f
        )
        val srcPts = floatArrayOf(
            pts[0].first * source.width, pts[0].second * source.height,
            pts[1].first * source.width, pts[1].second * source.height,
            pts[2].first * source.width, pts[2].second * source.height,
            pts[3].first * source.width, pts[3].second * source.height
        )
        val outW = min(1400, max(400, ((pts[1].first - pts[0].first) * source.width).roundToInt().coerceAtLeast(400)))
        val outH = min(1980, max(500, ((pts[3].second - pts[0].second) * source.height).roundToInt().coerceAtLeast(500)))
        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val matrix = Matrix()
        matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        val warped = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warped)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cm = when (filter) {
            ScanFilterMode.ORIGINAL -> ColorMatrix()
            ScanFilterMode.MAGIC_ENHANCE -> ColorMatrix(
                floatArrayOf(
                    1.28f, 0f, 0f, 0f, -15f,
                    0f, 1.28f, 0f, 0f, -15f,
                    0f, 0f, 1.28f, 0f, -15f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ScanFilterMode.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            ScanFilterMode.BLACK_AND_WHITE -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            3.0f, 0f, 0f, 0f, -260f,
                            0f, 3.0f, 0f, 0f, -260f,
                            0f, 0f, 3.0f, 0f, -260f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }
        val t = (-0.5f * contrast + 0.5f) * 255f + brightness
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, t,
                    0f, contrast, 0f, 0f, t,
                    0f, 0f, contrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(source, matrix, paint)

        return if (rotationDegrees % 360 != 0) {
            val rm = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, rm, true)
            warped.recycle()
            rotated
        } else {
            warped
        }
    }
}
