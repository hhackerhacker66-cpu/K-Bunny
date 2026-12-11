package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LocalStorageManager
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.data.model.DuplexMode
import com.example.data.model.PhotoAlignment
import com.example.data.model.PrintSettings
import com.example.data.model.ScanJobSettings
import com.example.engine.drivers.PrinterDriverRegistry
import com.example.engine.ipp.IppClient
import com.example.engine.ipp.IppCodec
import com.example.engine.raster.RasterEncoders
import com.example.engine.scanner.EsclScannerEngine
import com.example.engine.usb.UsbPrinterManager
import com.example.studio.BarcodeQrGenerator
import com.example.studio.IdCardData
import com.example.studio.IdCardRenderer
import com.example.studio.ImageStudioEngine
import com.example.studio.InvoiceData
import com.example.studio.InvoiceLineItem
import com.example.studio.NoticePosterData
import com.example.studio.PhotocopyFilter
import com.example.studio.PrintableTemplateType
import com.example.studio.TemplateDocumentEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app identity string matches Easy Print`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Easy Print", context.getString(R.string.app_name))
        assertEquals("EASY PRINT", context.getString(R.string.brand_title))
        assertEquals("Made by MANIDEEP", context.getString(R.string.brand_creator))
    }

    @Test
    fun `IPP codec encodes Print-Job with duplex, Hold-Job, Release-Job and decodes telemetry`() {
        val reqBytes = IppCodec.encodePrintJobHeader(
            printerUri = "ipp://192.168.1.50:631/ipp/print",
            jobName = "PassportSheet",
            documentFormat = "application/pdf",
            copies = 2,
            media = PaperSize.A4.ippMediaName,
            colorMode = "color",
            qualityEnum = 4,
            orientationEnum = 3,
            sides = DuplexMode.DUPLEX_LONG_EDGE.ippValue,
            requestId = 42
        )
        assertTrue(reqBytes.size > 40)
        assertEquals(2.toByte(), reqBytes[0]) // IPP 2.0 major
        assertEquals(0.toByte(), reqBytes[1]) // IPP 2.0 minor
        assertEquals(0x03.toByte(), reqBytes.last()) // end-of-attributes tag
        assertTrue(String(reqBytes, StandardCharsets.US_ASCII).contains("two-sided-long-edge"))

        val holdBytes = IppCodec.encodeHoldJob("ipp://192.168.1.50:631/ipp/print", 108, requestId = 43)
        assertEquals(0x00.toByte(), holdBytes[2])
        assertEquals(0x0C.toByte(), holdBytes[3]) // OP_HOLD_JOB

        val releaseBytes = IppCodec.encodeReleaseJob("ipp://192.168.1.50:631/ipp/print", 108, requestId = 44)
        assertEquals(0x00.toByte(), releaseBytes[2])
        assertEquals(0x0D.toByte(), releaseBytes[3]) // OP_RELEASE_JOB

        // Build synthetic IPP successful-ok response with make-and-model, job-id, media-ready, and marker-levels
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(2); out.writeByte(0)
        out.writeShort(0x0000) // successful-ok
        out.writeInt(42)
        out.writeByte(0x04) // printer-attributes-tag
        val k1 = "printer-make-and-model".toByteArray(StandardCharsets.UTF_8)
        val v1 = "HP Smart Tank 580-590 series".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x41); out.writeShort(k1.size); out.write(k1); out.writeShort(v1.size); out.write(v1)
        val k2 = "job-id".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x21); out.writeShort(k2.size); out.write(k2); out.writeShort(4); out.writeInt(108)
        val k3 = "media-ready".toByteArray(StandardCharsets.UTF_8)
        val v3 = "iso_a4_210x297mm".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x44); out.writeShort(k3.size); out.write(k3); out.writeShort(v3.size); out.write(v3)
        val k4 = "marker-levels".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x21); out.writeShort(k4.size); out.write(k4); out.writeShort(4); out.writeInt(82)
        out.writeByte(0x03)
        out.flush()

        val decoded = IppCodec.decodeResponse(baos.toByteArray())
        assertTrue(decoded.isSuccess)
        assertEquals("HP Smart Tank 580-590 series", decoded.firstValue("printer-make-and-model"))
        assertEquals("108", decoded.firstValue("job-id"))
        assertEquals("iso_a4_210x297mm", decoded.firstValue("media-ready"))
        assertEquals("82", decoded.firstValue("marker-levels"))
    }

    @Test
    fun `raster encoders produce valid PWG Raster, URF, PCLm, PCL, ESC-PR, N-Up, and recommendations`() {
        assertEquals(listOf(0, 1, 2, 4), RasterEncoders.parsePageRange("1-3, 5", 6))
        assertEquals(listOf(0, 1, 2), RasterEncoders.parsePageRange("All", 3))
        assertEquals(PaperSize.PHOTO_4X6, RasterEncoders.recommendPaperSize(1800, 1200, isPhoto = true))
        assertEquals(PaperSize.A4, RasterEncoders.recommendPaperSize(2480, 3508, isPhoto = false))

        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val pwg = RasterEncoders.encodePwgRaster(listOf(bmp), 300, ColorMode.COLOR)
        assertEquals("RaS2", String(pwg, 0, 4, StandardCharsets.US_ASCII))
        assertTrue(pwg.size > 1800)

        val urf = RasterEncoders.encodeUrfRaster(listOf(bmp), 300, ColorMode.COLOR)
        assertEquals("UNIRAST\u0000", String(urf, 0, 8, StandardCharsets.US_ASCII))
        assertTrue(urf.size > 44)

        val pclm = RasterEncoders.encodePclm(listOf(bmp), 300, ColorMode.COLOR)
        val pclmHead = String(pclm, 0, minOf(64, pclm.size), StandardCharsets.US_ASCII)
        assertTrue(pclmHead.startsWith("%PDF-1.7"))
        assertTrue(pclmHead.contains("%PCLm"))

        val pcl = RasterEncoders.encodePclRaster(listOf(bmp), 300)
        val pclText = String(pcl, 0, 64, StandardCharsets.US_ASCII)
        assertTrue(pclText.contains("@PJL ENTER LANGUAGE=PCL"))

        val escpr = RasterEncoders.encodeEscPr(listOf(bmp), 300)
        assertTrue(escpr.size > 50)

        val nUpSheet = RasterEncoders.layoutBitmapOnPrintSheet(
            source = bmp,
            settings = PrintSettings(
                paperSize = PaperSize.PHOTO_4X6,
                borderless = true,
                photosPerSheet = 4,
                photoAlignment = PhotoAlignment.CENTER
            ),
            sheetWidthPx = 400,
            sheetHeightPx = 600
        )
        assertEquals(400, nUpSheet.width)
        assertEquals(600, nUpSheet.height)

        nUpSheet.recycle()
        bmp.recycle()
    }

    @Test
    fun `eSCL XML parser extracts HP Smart Tank capabilities and builds ScanSettings XML`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = EsclScannerEngine(LocalStorageManager(context), UsbPrinterManager(context))
        val sampleXml = """
            <scan:ScannerCapabilities xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03">
              <scan:Platen>
                <scan:PlatenInputCaps>
                  <scan:MaxWidth>2550</scan:MaxWidth>
                  <scan:MaxHeight>3508</scan:MaxHeight>
                  <scan:ColorModes>
                    <scan:ColorMode>RGB24</scan:ColorMode>
                    <scan:ColorMode>Grayscale8</scan:ColorMode>
                  </scan:ColorModes>
                  <scan:DiscreteResolutions>
                    <scan:DiscreteResolution><scan:XResolution>150</scan:XResolution></scan:DiscreteResolution>
                    <scan:DiscreteResolution><scan:XResolution>300</scan:XResolution></scan:DiscreteResolution>
                  </scan:DiscreteResolutions>
                </scan:PlatenInputCaps>
              </scan:Platen>
            </scan:ScannerCapabilities>
        """.trimIndent()

        val parsed = engine.parseCapabilitiesXml(sampleXml)
        assertEquals(listOf(150, 300), parsed.dpis)
        assertTrue(parsed.colorModes.contains(ColorMode.COLOR))
        assertTrue(parsed.colorModes.contains(ColorMode.GRAYSCALE))

        val reqXml = engine.buildScanSettingsXml(ScanJobSettings(resolutionDpi = 300, colorMode = ColorMode.COLOR))
        assertTrue(reqXml.contains("<scan:XResolution>300</scan:XResolution>"))
        assertTrue(reqXml.contains("<scan:ColorMode>RGB24</scan:ColorMode>"))
    }

    @Test
    fun `driver registry resolves HP Smart Tank 589, Canon, and Brother drivers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = PrinterDriverRegistry(IppClient(), UsbPrinterManager(context))

        val hp589 = DiscoveredPrinter(
            id = "hp589",
            name = "HP Smart Tank 589",
            model = "HP Smart Tank 580-590 series",
            transport = PrinterTransport.WIFI_IPP,
            protocol = PrinterProtocol.IPP_PDF,
            hostAddress = "192.168.1.25",
            driverId = "hp_smart_tank_589"
        )
        assertEquals("hp_smart_tank_589", registry.resolveDriver(hp589)?.driverId)

        val canon = DiscoveredPrinter(
            id = "canon_g3010",
            name = "Canon PIXMA G3010",
            model = "Canon G3000 series",
            transport = PrinterTransport.WIFI_IPP,
            protocol = PrinterProtocol.IPP_URF,
            hostAddress = "192.168.1.30",
            driverId = "canon_driver"
        )
        assertEquals("canon_driver", registry.resolveDriver(canon)?.driverId)

        val brother = DiscoveredPrinter(
            id = "brother_dcp",
            name = "Brother DCP-T420W",
            model = "Brother DCP-T420W",
            transport = PrinterTransport.WIFI_IPP,
            protocol = PrinterProtocol.IPP_PCLM,
            hostAddress = "192.168.1.35",
            driverId = "brother_driver"
        )
        assertEquals("brother_driver", registry.resolveDriver(brother)?.driverId)

        // Regression check: USB OTG printing drivers remain intact after Wi-Fi upgrade
        val usbHp = DiscoveredPrinter(
            id = "usb_hp589",
            name = "HP Smart Tank 589 (USB)",
            model = "HP Smart Tank 589",
            transport = PrinterTransport.USB_OTG,
            protocol = PrinterProtocol.IPP_USB,
            usbVendorId = 0x03F0,
            driverId = "hp_smart_tank_589"
        )
        assertEquals("hp_smart_tank_589", registry.resolveDriver(usbHp)?.driverId)
    }

    @Test
    fun `studio generators render passport sheet, QR, barcode, and ID card`() {
        val src = Bitmap.createBitmap(200, 240, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
        val sheet = ImageStudioEngine.composePassportSheet(
            source = src,
            photoWidthMm = 35f,
            photoHeightMm = 45f,
            sheetPaper = PaperSize.PHOTO_4X6,
            photoCount = 6,
            zoom = 1.0f,
            offsetXFraction = 0f,
            offsetYFraction = 0f,
            replaceBackground = true,
            backgroundColor = Color.WHITE,
            dpi = 120
        )
        assertTrue(sheet.width > 400 && sheet.height > 600)

        val qr = BarcodeQrGenerator.generateQrCodeBitmap("GOPI PRINT|GP-2026", 180)
        assertEquals(180, qr.width)

        val barcode = BarcodeQrGenerator.generateCode128Bitmap("GP-2026-01", 320, 80)
        assertEquals(320, barcode.width)

        val front = IdCardRenderer.renderFront(IdCardData(), src, null, dpi = 150)
        val back = IdCardRenderer.renderBack(IdCardData(), dpi = 150)
        assertTrue(front.width > 400 && back.width > 400)

        src.recycle(); sheet.recycle(); qr.recycle(); barcode.recycle(); front.recycle(); back.recycle()
    }

    @Test
    fun `TemplateDocumentEngine renders photocopy, ID 2-in-1, calendar, invoice, notice with QR, and valid PDF`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sample = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        val copySheet = TemplateDocumentEngine.renderSinglePhotocopySheet(
            source = sample,
            paperSize = PaperSize.A4,
            filter = PhotocopyFilter.BW_XEROX,
            dpi = 96
        )
        assertTrue(copySheet.width >= 480 && copySheet.height >= 640)

        val id2in1 = TemplateDocumentEngine.renderIdTwoInOneCopySheet(
            front = sample,
            back = sample,
            paperSize = PaperSize.A4,
            filter = PhotocopyFilter.GRAYSCALE,
            dpi = 96
        )
        assertTrue(id2in1.width >= 480 && id2in1.height >= 640)

        val calBmp = TemplateDocumentEngine.renderPrintableTemplate(
            type = PrintableTemplateType.MONTHLY_CALENDAR,
            paperSize = PaperSize.A4,
            monthZeroBased = 0,
            year = 2026,
            dpi = 96
        )
        assertTrue(calBmp.width >= 480 && calBmp.height >= 640)

        val inv = InvoiceData(
            businessName = "Easy Print Shop",
            taxPercent = 18.0,
            items = listOf(
                InvoiceLineItem("A4 Prints", 10, 5.0),
                InvoiceLineItem("ID Lamination", 2, 25.0)
            )
        )
        assertEquals(100.0, inv.subtotal, 0.01)
        assertEquals(18.0, inv.taxAmount, 0.01)
        assertEquals(118.0, inv.grandTotal, 0.01)
        val invBmp = TemplateDocumentEngine.renderBusinessInvoice(inv, PaperSize.A4, dpi = 96)
        assertTrue(invBmp.width >= 480 && invBmp.height >= 640)

        val noticeBmp = TemplateDocumentEngine.renderNoticePoster(
            NoticePosterData(
                headline = "FREE WI-FI",
                body = "Connect using QR code",
                qrContent = "WIFI:T:WPA;S:EasyPrint;P:12345678;;",
                paperSize = PaperSize.A4
            ),
            dpi = 96
        )
        assertTrue(noticeBmp.width >= 480 && noticeBmp.height >= 640)

        val pdfOut = File(context.cacheDir, "test_invoice_export.pdf")
        TemplateDocumentEngine.exportBitmapToSinglePagePdf(invBmp, PaperSize.A4, pdfOut)
        assertTrue(pdfOut.exists() && pdfOut.length() > 100)
        pdfOut.delete()

        sample.recycle(); copySheet.recycle(); id2in1.recycle(); calBmp.recycle(); invBmp.recycle(); noticeBmp.recycle()
    }
}
