package com.example.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.model.MarginPreset
import com.example.data.model.PageOrientation
import com.example.data.model.PaperSize
import com.example.engine.raster.RasterEncoders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% Local Offline PDF Toolkit powered by Android PdfRenderer & PdfDocument.
 * Supports Image->PDF, PDF->Images, Merge, Split, Rotate, Compress, and Thumbnail Preview.
 */
object PdfToolkit {

    suspend fun getPageCount(pdfFile: File): Int = withContext(Dispatchers.IO) {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(0)
    }

    suspend fun renderPdfPageBitmap(pdfFile: File, pageIndex: Int, targetWidth: Int = 900): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (pageIndex !in 0 until renderer.pageCount) return@runCatching null
                        renderer.openPage(pageIndex).use { page ->
                            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                            val w = targetWidth.coerceIn(200, 1800)
                            val h = (page.height * scale).roundToInt().coerceIn(200, 2400)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }

    suspend fun imagesToPdf(
        imageFiles: List<File>,
        paperSize: PaperSize = PaperSize.A4,
        orientation: PageOrientation = PageOrientation.PORTRAIT,
        margins: MarginPreset = MarginPreset.NARROW,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        val pageW = if (orientation == PageOrientation.PORTRAIT) paperSize.widthPoints else paperSize.heightPoints
        val pageH = if (orientation == PageOrientation.PORTRAIT) paperSize.heightPoints else paperSize.widthPoints
        val marginPts = (margins.marginMm / 25.4f) * 72f

        imageFiles.forEachIndexed { idx, file ->
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@forEachIndexed
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
            val page = doc.startPage(pageInfo)
            page.canvas.drawColor(Color.WHITE)
            val availW = pageW - marginPts * 2
            val availH = pageH - marginPts * 2
            val scale = min(availW / bmp.width, availH / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val left = (pageW - dw) / 2f
            val top = (pageH - dh) / 2f
            page.canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            bmp.recycle()
        }
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
        outputFile
    }

    suspend fun bitmapsToPdf(
        bitmaps: List<Bitmap>,
        paperSize: PaperSize = PaperSize.A4,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        val pageW = paperSize.widthPoints
        val pageH = paperSize.heightPoints
        bitmaps.forEachIndexed { idx, bmp ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
            val page = doc.startPage(pageInfo)
            page.canvas.drawColor(Color.WHITE)
            val scale = min(pageW.toFloat() / bmp.width, pageH.toFloat() / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val left = (pageW - dw) / 2f
            val top = (pageH - dh) / 2f
            page.canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
        }
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
        outputFile
    }

    suspend fun pdfToImages(
        pdfFile: File,
        outputDir: File,
        dpi: Int = 180
    ): List<File> = withContext(Dispatchers.IO) {
        val outFiles = mutableListOf<File>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val w = ((page.width / 72f) * dpi).roundToInt().coerceIn(300, 2200)
                        val h = ((page.height / 72f) * dpi).roundToInt().coerceIn(300, 3000)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val imgFile = File(outputDir, "${pdfFile.nameWithoutExtension}_page_${i + 1}.jpg")
                        FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                        bmp.recycle()
                        outFiles.add(imgFile)
                    }
                }
            }
        }
        outFiles
    }

    suspend fun mergePdfs(pdfFiles: List<File>, outputFile: File): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        var outPageNum = 1
        pdfFiles.forEach { file ->
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val w = (page.width * 2).coerceIn(400, 1800)
                            val h = (page.height * 2).coerceIn(400, 2400)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val outInfo = PdfDocument.PageInfo.Builder(page.width, page.height, outPageNum++).create()
                            val outPage = doc.startPage(outInfo)
                            outPage.canvas.drawBitmap(bmp, null, RectF(0f, 0f, page.width.toFloat(), page.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                            doc.finishPage(outPage)
                            bmp.recycle()
                        }
                    }
                }
            }
        }
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
        outputFile
    }

    suspend fun splitOrRotatePdf(
        pdfFile: File,
        pageRangeExpr: String,
        rotationDegrees: Int,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val indices = RasterEncoders.parsePageRange(pageRangeExpr, renderer.pageCount)
                indices.forEachIndexed { outIdx, pageIdx ->
                    renderer.openPage(pageIdx).use { page ->
                        val w = (page.width * 2).coerceIn(400, 1800)
                        val h = (page.height * 2).coerceIn(400, 2400)
                        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        raw.eraseColor(Color.WHITE)
                        page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                        val finalBmp = if (rotationDegrees % 360 != 0) {
                            val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { raw.recycle() }
                        } else raw

                        val swapped = (rotationDegrees % 180 != 0)
                        val outW = if (swapped) page.height else page.width
                        val outH = if (swapped) page.width else page.height
                        val outInfo = PdfDocument.PageInfo.Builder(outW, outH, outIdx + 1).create()
                        val outPage = doc.startPage(outInfo)
                        outPage.canvas.drawBitmap(finalBmp, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                        doc.finishPage(outPage)
                        finalBmp.recycle()
                    }
                }
            }
        }
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
        outputFile
    }

    suspend fun compressPdf(
        pdfFile: File,
        jpegQuality: Int,
        dpi: Int,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val w = ((page.width / 72f) * dpi).roundToInt().coerceIn(300, 1500)
                        val h = ((page.height / 72f) * dpi).roundToInt().coerceIn(300, 2100)
                        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        raw.eraseColor(Color.WHITE)
                        page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                        val jpegBytes = ByteArrayOutputStream().apply {
                            raw.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 95), this)
                        }.toByteArray()
                        raw.recycle()
                        val compressed = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                        val outInfo = PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create()
                        val outPage = doc.startPage(outInfo)
                        outPage.canvas.drawBitmap(compressed, null, RectF(0f, 0f, page.width.toFloat(), page.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                        doc.finishPage(outPage)
                        compressed.recycle()
                    }
                }
            }
        }
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
        outputFile
    }
}
