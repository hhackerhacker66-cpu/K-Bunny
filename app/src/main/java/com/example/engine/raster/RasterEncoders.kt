package com.example.engine.raster

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.model.ColorMode
import com.example.data.model.PageOrientation
import com.example.data.model.PaperSize
import com.example.data.model.PhotoAlignment
import com.example.data.model.PrintSettings
import com.example.data.model.ScaleMode
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Native PDF Rasterizer + Print-Ready PDF Composer + PWG Raster 2.0 + Apple URF + PCLm + PCL + ESC/P-R Binary Encoders.
 * Also provides N-Up multi-photo sheet layout, photo positioning, and automatic paper-size recommendation.
 */
object RasterEncoders {

    fun parsePageRange(rangeExpr: String, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val trimmed = rangeExpr.trim()
        if (trimmed.isEmpty() || trimmed.equals("All", ignoreCase = true)) {
            return (0 until totalPages).toList()
        }
        val result = linkedSetOf<Int>()
        trimmed.split(",").forEach { token ->
            val part = token.trim()
            if (part.contains("-")) {
                val bounds = part.split("-")
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null) {
                    val lo = min(start, end).coerceIn(1, totalPages)
                    val hi = max(start, end).coerceIn(1, totalPages)
                    for (p in lo..hi) result.add(p - 1)
                }
            } else {
                part.toIntOrNull()?.let { p ->
                    if (p in 1..totalPages) result.add(p - 1)
                }
            }
        }
        return if (result.isEmpty()) (0 until totalPages).toList() else result.toList()
    }

    /**
     * Recommends the closest matching paper size based on a document or image's natural aspect ratio.
     */
    fun recommendPaperSize(widthPx: Int, heightPx: Int, isPhoto: Boolean): PaperSize {
        if (widthPx <= 0 || heightPx <= 0) return PaperSize.A4
        val ratio = min(widthPx, heightPx).toFloat() / max(widthPx, heightPx).toFloat()
        return if (isPhoto) {
            when {
                abs(ratio - (4f / 6f)) < 0.05f -> PaperSize.PHOTO_4X6
                abs(ratio - (5f / 7f)) < 0.05f -> PaperSize.PHOTO_5X7
                abs(ratio - (6f / 8f)) < 0.05f -> PaperSize.PHOTO_6X8
                else -> PaperSize.PHOTO_4X6
            }
        } else {
            if (abs(ratio - (215.9f / 279.4f)) < 0.025f) PaperSize.LETTER else PaperSize.A4
        }
    }

    /**
     * Efficiently rasterizes selected pages of a PDF one page at a time so large PDFs never blow memory.
     */
    fun rasterizePdfPages(
        pdfFile: File,
        settings: PrintSettings,
        maxDpi: Int = settings.quality.dpi
    ): List<Bitmap> {
        val pages = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val indices = parsePageRange(settings.pageRange, renderer.pageCount)
                val targetDpi = maxDpi.coerceIn(72, 300)
                val (targetW, targetH) = computePaperPixelSize(settings, targetDpi)
                indices.forEach { idx ->
                    renderer.openPage(idx).use { page ->
                        val rawW = ((page.width / 72f) * targetDpi).roundToInt().coerceIn(200, 2600)
                        val rawH = ((page.height / 72f) * targetDpi).roundToInt().coerceIn(200, 3600)
                        val raw = Bitmap.createBitmap(rawW, rawH, Bitmap.Config.ARGB_8888)
                        raw.eraseColor(Color.WHITE)
                        page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val formatted = layoutBitmapOnPrintSheet(raw, settings, targetW, targetH)
                        raw.recycle()
                        pages.add(formatted)
                    }
                }
            }
        }
        return pages
    }

    fun computePaperPixelSize(settings: PrintSettings, dpi: Int): Pair<Int, Int> {
        val wMm = if (settings.orientation == PageOrientation.PORTRAIT) {
            settings.effectiveWidthMm
        } else {
            settings.effectiveHeightMm
        }
        val hMm = if (settings.orientation == PageOrientation.PORTRAIT) {
            settings.effectiveHeightMm
        } else {
            settings.effectiveWidthMm
        }
        val pxW = ((wMm / 25.4f) * dpi).roundToInt().coerceIn(200, 2600)
        val pxH = ((hMm / 25.4f) * dpi).roundToInt().coerceIn(200, 3600)
        return pxW to pxH
    }

    /**
     * Lays out an image/page onto the configured paper sheet with rotation, borderless/margins,
     * N-Up multiple photos per sheet (1/2/4/6), positioning alignment, scale mode, and color mode.
     */
    fun layoutBitmapOnPrintSheet(
        source: Bitmap,
        settings: PrintSettings,
        sheetWidthPx: Int,
        sheetHeightPx: Int
    ): Bitmap {
        val rotated = if (settings.rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(settings.rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source
        }

        val out = Bitmap.createBitmap(sheetWidthPx, sheetHeightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val paperWidthMm = if (settings.orientation == PageOrientation.PORTRAIT) {
            settings.effectiveWidthMm
        } else {
            settings.effectiveHeightMm
        }
        val marginPx = (settings.effectiveMarginMm / paperWidthMm) * sheetWidthPx
        val contentRect = RectF(
            marginPx,
            marginPx,
            (sheetWidthPx - marginPx).coerceAtLeast(marginPx + 10f),
            (sheetHeightPx - marginPx).coerceAtLeast(marginPx + 10f)
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        when (settings.colorMode) {
            ColorMode.COLOR -> Unit
            ColorMode.GRAYSCALE -> {
                paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            ColorMode.BLACK_AND_WHITE -> {
                val bw = ColorMatrix().apply { setSaturation(0f) }
                val contrast = ColorMatrix(
                    floatArrayOf(
                        2.8f, 0f, 0f, 0f, -230f,
                        0f, 2.8f, 0f, 0f, -230f,
                        0f, 0f, 2.8f, 0f, -230f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                bw.postConcat(contrast)
                paint.colorFilter = ColorMatrixColorFilter(bw)
            }
        }

        val nUp = settings.photosPerSheet.coerceIn(1, 6)
        val (cols, rows) = when (nUp) {
            2 -> 1 to 2
            4 -> 2 to 2
            6 -> 2 to 3
            else -> 1 to 1
        }
        val gap = if (nUp > 1) max(8f, sheetWidthPx * 0.018f) else 0f
        val cellW = (contentRect.width() - gap * (cols - 1)) / cols
        val cellH = (contentRect.height() - gap * (rows - 1)) / rows

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val cellRect = RectF(
                    contentRect.left + c * (cellW + gap),
                    contentRect.top + r * (cellH + gap),
                    contentRect.left + c * (cellW + gap) + cellW,
                    contentRect.top + r * (cellH + gap) + cellH
                )
                val destRect = computePositionedRect(
                    srcW = rotated.width.toFloat(),
                    srcH = rotated.height.toFloat(),
                    cell = cellRect,
                    scaleMode = settings.scaleMode,
                    alignment = settings.photoAlignment
                )
                canvas.save()
                canvas.clipRect(cellRect)
                canvas.drawBitmap(rotated, null, destRect, paint)
                canvas.restore()
            }
        }

        if (rotated !== source) rotated.recycle()
        return out
    }

    private fun computePositionedRect(
        srcW: Float,
        srcH: Float,
        cell: RectF,
        scaleMode: ScaleMode,
        alignment: PhotoAlignment
    ): RectF {
        val (dw, dh) = when (scaleMode) {
            ScaleMode.FIT_TO_PAGE -> {
                val scale = min(cell.width() / srcW, cell.height() / srcH)
                (srcW * scale) to (srcH * scale)
            }
            ScaleMode.FILL_PAGE -> {
                val scale = max(cell.width() / srcW, cell.height() / srcH)
                (srcW * scale) to (srcH * scale)
            }
            ScaleMode.ACTUAL_SIZE -> min(srcW, cell.width()) to min(srcH, cell.height())
        }
        val left = when (alignment) {
            PhotoAlignment.TOP_LEFT -> cell.left
            else -> cell.centerX() - dw / 2f
        }
        val top = when (alignment) {
            PhotoAlignment.TOP_LEFT, PhotoAlignment.TOP_CENTER -> cell.top
            PhotoAlignment.BOTTOM_CENTER -> cell.bottom - dh
            PhotoAlignment.CENTER -> cell.centerY() - dh / 2f
        }
        return RectF(left, top, left + dw, top + dh)
    }

    fun buildPrintPdfFromBitmaps(pages: List<Bitmap>, settings: PrintSettings): ByteArray {
        val doc = PdfDocument()
        val wMm = if (settings.orientation == PageOrientation.PORTRAIT) settings.effectiveWidthMm else settings.effectiveHeightMm
        val hMm = if (settings.orientation == PageOrientation.PORTRAIT) settings.effectiveHeightMm else settings.effectiveWidthMm
        val pageW = ((wMm / 25.4f) * 72f).roundToInt().coerceAtLeast(100)
        val pageH = ((hMm / 25.4f) * 72f).roundToInt().coerceAtLeast(100)
        pages.forEachIndexed { idx, bmp ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
            val page = doc.startPage(pageInfo)
            page.canvas.drawColor(Color.WHITE)
            page.canvas.drawBitmap(bmp, null, RectF(0f, 0f, pageW.toFloat(), pageH.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
        }
        val baos = ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        return baos.toByteArray()
    }

    /**
     * PWG Raster 2.0 (`image/pwg-raster`) encoder (`RaS2` sync + 1796-byte header + PackBits RLE).
     */
    fun encodePwgRaster(pages: List<Bitmap>, dpi: Int, colorMode: ColorMode): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.write("RaS2".toByteArray(StandardCharsets.US_ASCII))

        val isColor = colorMode == ColorMode.COLOR
        val bytesPerPixel = if (isColor) 3 else 1
        val colorSpace = if (isColor) 19 else 18

        pages.forEach { bmp ->
            val w = bmp.width
            val h = bmp.height
            val header = ByteArray(1796)
            val sig = "PwgRaster".toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(sig, 0, header, 0, sig.size)
            writeBeInt(header, 276, dpi)
            writeBeInt(header, 280, dpi)
            writeBeInt(header, 372, w)
            writeBeInt(header, 376, h)
            writeBeInt(header, 384, 8)
            writeBeInt(header, 388, bytesPerPixel * 8)
            writeBeInt(header, 392, w * bytesPerPixel)
            writeBeInt(header, 396, 0)
            writeBeInt(header, 400, colorSpace)
            writeBeInt(header, 420, if (isColor) 3 else 1)
            out.write(header)
            writePackedScanlines(out, bmp, isColor, colorMode)
        }
        out.flush()
        return baos.toByteArray()
    }

    /**
     * Apple URF Raster (`image/urf`) encoder (`UNIRAST\0` + page count + 32-byte page header + PackBits RLE).
     * Supported natively by HP, Canon, Epson, and Brother IPP/AirPrint printers.
     */
    fun encodeUrfRaster(pages: List<Bitmap>, dpi: Int, colorMode: ColorMode): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        // UNIRAST magic (8 bytes) + big-endian uint32 page count
        out.write("UNIRAST\u0000".toByteArray(StandardCharsets.US_ASCII))
        out.writeInt(pages.size)

        val isColor = colorMode == ColorMode.COLOR
        val bpp: Byte = if (isColor) 24 else 8
        val colorSpace: Byte = if (isColor) 1 else 0 // 1 = sRGB, 0 = Luminance/W
        val quality: Byte = when {
            dpi >= 600 -> 5
            dpi >= 300 -> 4
            else -> 3
        }

        pages.forEach { bmp ->
            // 32-byte URF page header
            val hdr = ByteArray(32)
            hdr[0] = bpp
            hdr[1] = colorSpace
            hdr[2] = 0 // Duplex (0=none)
            hdr[3] = quality
            // bytes 4..11: media type/input/output/unknown (0 = auto)
            writeBeInt(hdr, 12, bmp.width)
            writeBeInt(hdr, 16, bmp.height)
            writeBeInt(hdr, 20, dpi)
            // bytes 24..31 reserved 0
            out.write(hdr)
            writePackedScanlines(out, bmp, isColor, colorMode)
        }
        out.flush()
        return baos.toByteArray()
    }

    /**
     * PCLm (`application/PCLm`) strip-based JPEG PDF-subset encoder.
     * Widely accepted by HP Smart Tank, Canon PIXMA/MAXIFY, and Brother Wi-Fi IPP printers.
     */
    fun encodePclm(pages: List<Bitmap>, dpi: Int, colorMode: ColorMode): ByteArray {
        val baos = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) = baos.write(s.toByteArray(StandardCharsets.US_ASCII))

        writeAscii("%PDF-1.7\n%PCLm 1.0\n")

        // Object 1: Catalog, Object 2: Pages root
        val pageObjIds = mutableListOf<Int>()
        var nextObjId = 3
        val pageDescriptors = mutableListOf<Triple<Int, Bitmap, ByteArray>>()
        pages.forEach { bmp ->
            val jpeg = ByteArrayOutputStream().apply {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, this)
            }.toByteArray()
            val pageObj = nextObjId
            nextObjId += 3 // page, content, image XObject
            pageObjIds.add(pageObj)
            pageDescriptors.add(Triple(pageObj, bmp, jpeg))
        }

        offsets.add(baos.size())
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        offsets.add(baos.size())
        val kids = pageObjIds.joinToString(" ") { "$it 0 R" }
        writeAscii("2 0 obj\n<< /Type /Pages /Count ${pages.size} /Kids [ $kids ] >>\nendobj\n")

        val colorSpace = if (colorMode == ColorMode.COLOR) "/DeviceRGB" else "/DeviceGray"
        val scaleFactor = 72f / dpi.coerceAtLeast(72)

        pageDescriptors.forEach { (pageObj, bmp, jpegBytes) ->
            val contentObj = pageObj + 1
            val imgObj = pageObj + 2
            val wPts = (bmp.width * scaleFactor).roundToInt().coerceAtLeast(72)
            val hPts = (bmp.height * scaleFactor).roundToInt().coerceAtLeast(72)

            offsets.add(baos.size())
            writeAscii(
                "$pageObj 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $wPts $hPts] " +
                    "/Resources << /XObject << /Image0 $imgObj 0 R >> >> /Contents $contentObj 0 R >>\nendobj\n"
            )

            val contentStream = "q $wPts 0 0 $hPts 0 0 cm /Image0 Do Q\n"
            offsets.add(baos.size())
            writeAscii(
                "$contentObj 0 obj\n<< /Length ${contentStream.length} >>\nstream\n$contentStream\nendstream\nendobj\n"
            )

            offsets.add(baos.size())
            writeAscii(
                "$imgObj 0 obj\n<< /Type /XObject /Subtype /Image /Width ${bmp.width} /Height ${bmp.height} " +
                    "/ColorSpace $colorSpace /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpegBytes.size} >>\nstream\n"
            )
            baos.write(jpegBytes)
            writeAscii("\nendstream\nendobj\n")
        }

        val xrefOffset = baos.size()
        writeAscii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { off ->
            writeAscii(String.format("%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return baos.toByteArray()
    }

    fun encodePclRaster(pages: List<Bitmap>, dpi: Int = 300): ByteArray {
        val baos = ByteArrayOutputStream()
        fun writeAscii(s: String) = baos.write(s.toByteArray(StandardCharsets.US_ASCII))

        writeAscii("\u001B%-12345X@PJL JOB NAME=\"GOPI PRINT\"\r\n@PJL ENTER LANGUAGE=PCL\r\n")
        writeAscii("\u001BE")
        writeAscii("\u001B&l26A")
        writeAscii("\u001B*t${dpi}R")

        pages.forEach { bmp ->
            val w = bmp.width
            val h = bmp.height
            val bytesPerRow = (w + 7) / 8
            val rowPixels = IntArray(w)
            val rowBits = ByteArray(bytesPerRow)

            writeAscii("\u001B*r1A")
            for (y in 0 until h) {
                bmp.getPixels(rowPixels, 0, w, 0, y, w, 1)
                rowBits.fill(0)
                for (x in 0 until w) {
                    val c = rowPixels[x]
                    val luma = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c))
                    if (luma < 160f) {
                        rowBits[x / 8] = (rowBits[x / 8].toInt() or (1 shl (7 - (x % 8)))).toByte()
                    }
                }
                writeAscii("\u001B*b${bytesPerRow}W")
                baos.write(rowBits)
            }
            writeAscii("\u001B*rB")
            baos.write(0x0C)
        }
        writeAscii("\u001BE\u001B%-12345X")
        return baos.toByteArray()
    }

    fun encodeEscPr(pages: List<Bitmap>, dpi: Int = 300): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0x1B, 0x40))
        baos.write("\u001B(R\u0008\u0000\u0000REMOTE1".toByteArray(StandardCharsets.US_ASCII))
        baos.write("escpr".toByteArray(StandardCharsets.US_ASCII))

        pages.forEachIndexed { idx, bmp ->
            val jpg = ByteArrayOutputStream().apply {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, this)
            }.toByteArray()
            baos.write("dsnd".toByteArray(StandardCharsets.US_ASCII))
            val lenBytes = ByteArray(4)
            writeBeInt(lenBytes, 0, jpg.size)
            baos.write(lenBytes)
            baos.write(jpg)
            if (idx < pages.lastIndex) baos.write(0x0C)
        }
        baos.write(byteArrayOf(0x1B, 0x00, 0x00, 0x00))
        return baos.toByteArray()
    }

    private fun writePackedScanlines(
        out: DataOutputStream,
        bmp: Bitmap,
        isColor: Boolean,
        colorMode: ColorMode
    ) {
        val w = bmp.width
        val h = bmp.height
        val bytesPerPixel = if (isColor) 3 else 1
        val pixels = IntArray(w)
        val lineBuf = ByteArray(w * bytesPerPixel)
        for (y in 0 until h) {
            bmp.getPixels(pixels, 0, w, 0, y, w, 1)
            if (isColor) {
                var p = 0
                for (x in 0 until w) {
                    val c = pixels[x]
                    lineBuf[p++] = Color.red(c).toByte()
                    lineBuf[p++] = Color.green(c).toByte()
                    lineBuf[p++] = Color.blue(c).toByte()
                }
            } else {
                for (x in 0 until w) {
                    val c = pixels[x]
                    val luma = ((0.299f * Color.red(c)) + (0.587f * Color.green(c)) + (0.114f * Color.blue(c))).roundToInt()
                    lineBuf[x] = if (colorMode == ColorMode.BLACK_AND_WHITE) {
                        if (luma < 150) 0 else 255.toByte()
                    } else {
                        luma.coerceIn(0, 255).toByte()
                    }
                }
            }
            out.writeByte(0)
            writePackBits(out, lineBuf, bytesPerPixel)
        }
    }

    private fun writePackBits(out: DataOutputStream, line: ByteArray, bpp: Int) {
        val pixelCount = line.size / bpp
        var i = 0
        while (i < pixelCount) {
            var run = 1
            while (i + run < pixelCount && run < 128 && pixelsEqual(line, i, i + run, bpp)) {
                run++
            }
            if (run > 1) {
                out.writeByte(run - 1)
                out.write(line, i * bpp, bpp)
                i += run
            } else {
                val start = i
                var literal = 1
                while (start + literal < pixelCount && literal < 128) {
                    if (start + literal + 1 < pixelCount &&
                        pixelsEqual(line, start + literal, start + literal + 1, bpp)
                    ) {
                        break
                    }
                    literal++
                }
                out.writeByte(257 - literal)
                out.write(line, start * bpp, literal * bpp)
                i += literal
            }
        }
    }

    private fun pixelsEqual(line: ByteArray, a: Int, b: Int, bpp: Int): Boolean {
        val offA = a * bpp
        val offB = b * bpp
        for (k in 0 until bpp) {
            if (line[offA + k] != line[offB + k]) return false
        }
        return true
    }

    private fun writeBeInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
