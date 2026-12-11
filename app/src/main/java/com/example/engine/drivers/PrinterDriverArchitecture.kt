package com.example.engine.drivers

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintSettings
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.engine.ipp.IppClient
import com.example.engine.ipp.IppCodec
import com.example.engine.raster.RasterEncoders
import com.example.engine.usb.UsbPrinterManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Modular, extensible internal Printer Driver Architecture.
 * Built-in driver modules: HP Smart Tank 589, Canon, Brother, Epson ESC/P-R,
 * Generic IPP Everywhere (PDF / PWG Raster / Apple URF / PCLm / JPEG), PCL Raster,
 * and Android Native Print Framework.
 */
interface PrinterDriver {
    val driverId: String
    val displayName: String
    val supportedProtocols: Set<PrinterProtocol>
    val supportedModelsSummary: String

    fun supports(printer: DiscoveredPrinter): Boolean

    suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult
}

data class DriverPrintResult(
    val success: Boolean,
    val protocolUsed: String,
    val ippJobId: Int? = null,
    val recoverable: Boolean = false,
    val message: String
)

class PrinterDriverRegistry(
    ippClient: IppClient,
    usbPrinterManager: UsbPrinterManager
) {
    private val drivers = mutableListOf<PrinterDriver>(
        HpSmartTank589Driver(ippClient, usbPrinterManager),
        CanonPrintDriver(ippClient, usbPrinterManager),
        BrotherPrintDriver(ippClient, usbPrinterManager),
        EscPrDriver(usbPrinterManager),
        GenericIppEverywhereDriver(ippClient, usbPrinterManager),
        PclRasterDriver(usbPrinterManager),
        AndroidPrintFrameworkDriver()
    )

    fun registerDriver(driver: PrinterDriver) {
        drivers.removeAll { it.driverId == driver.driverId }
        drivers.add(0, driver)
    }

    fun getAllDrivers(): List<PrinterDriver> = drivers.toList()

    fun resolveDriver(printer: DiscoveredPrinter): PrinterDriver? {
        return drivers.firstOrNull { it.driverId == printer.driverId && it.supports(printer) }
            ?: drivers.firstOrNull { it.supports(printer) }
    }
}

private fun encodeForIppProtocol(
    protocol: PrinterProtocol,
    pages: List<Bitmap>,
    settings: PrintSettings
): Pair<String, ByteArray> {
    val dpi = settings.quality.dpi.coerceAtMost(300)
    return when (protocol) {
        PrinterProtocol.IPP_PDF -> "application/pdf" to RasterEncoders.buildPrintPdfFromBitmaps(pages, settings)
        PrinterProtocol.IPP_URF -> "image/urf" to RasterEncoders.encodeUrfRaster(pages, dpi, settings.colorMode)
        PrinterProtocol.IPP_PCLM -> "application/PCLm" to RasterEncoders.encodePclm(pages, dpi, settings.colorMode)
        PrinterProtocol.IPP_JPEG -> {
            val jpg = ByteArrayOutputStream().apply {
                pages.first().compress(Bitmap.CompressFormat.JPEG, 95, this)
            }.toByteArray()
            "image/jpeg" to jpg
        }
        else -> "image/pwg-raster" to RasterEncoders.encodePwgRaster(pages, dpi, settings.colorMode)
    }
}

private suspend fun dispatchIppOverUsb(
    usbPrinterManager: UsbPrinterManager,
    printer: DiscoveredPrinter,
    jobName: String,
    pages: List<Bitmap>,
    settings: PrintSettings,
    brandTag: String,
    onStatus: (String, Float) -> Unit
): DriverPrintResult {
    val device = usbPrinterManager.findUsbDeviceByName(printer.usbDeviceName)
        ?: return DriverPrintResult(false, "$brandTag USB OTG", recoverable = true, message = "$brandTag USB printer disconnected. Reconnect OTG cable.")
    if (!usbPrinterManager.hasPermission(device)) {
        onStatus("Requesting Android USB Host permission...", 0.15f)
        if (!usbPrinterManager.requestUsbPermission(device)) {
            return DriverPrintResult(false, "$brandTag USB OTG", message = "USB permission was denied by the user.")
        }
    }

    onStatus("Encoding PWG Raster for $brandTag IPP-over-USB...", 0.30f)
    val pwgBytes = RasterEncoders.encodePwgRaster(pages, settings.quality.dpi.coerceAtMost(300), settings.colorMode)
    val ippHeader = IppCodec.encodePrintJobHeader(
        printerUri = "ipp://localhost:631/ipp/print",
        jobName = jobName,
        documentFormat = "image/pwg-raster",
        copies = settings.copies,
        media = settings.paperSize.ippMediaName,
        colorMode = settings.colorMode.ippValue,
        sides = settings.duplexMode.ippValue,
        qualityEnum = settings.quality.ippValue,
        orientationEnum = settings.orientation.ippValue
    )
    val fullPayload = ByteArray(ippHeader.size + pwgBytes.size)
    System.arraycopy(ippHeader, 0, fullPayload, 0, ippHeader.size)
    System.arraycopy(pwgBytes, 0, fullPayload, ippHeader.size, pwgBytes.size)

    onStatus("Streaming IPP-over-USB to $brandTag...", 0.45f)
    val res = usbPrinterManager.sendHttpOverIppUsb(
        device = device,
        method = "POST",
        path = "/ipp/print",
        contentType = "application/ipp",
        body = fullPayload,
        onProgress = { p -> onStatus("USB transfer ${(p * 100).toInt()}%...", 0.45f + p * 0.55f) }
    )
    return DriverPrintResult(res.success, "$brandTag IPP-over-USB (PWG Raster)", recoverable = !res.success, message = res.message)
}

/**
 * Priority Driver Module: HP Smart Tank 589 / 580 / 500 & HP Ink/Laser Series.
 */
class HpSmartTank589Driver(
    private val ippClient: IppClient,
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "hp_smart_tank_589"
    override val displayName = "HP Smart Tank 589 / HP IPP & PCLm Driver"
    override val supportedProtocols = setOf(
        PrinterProtocol.IPP_PDF,
        PrinterProtocol.IPP_PWG_RASTER,
        PrinterProtocol.IPP_URF,
        PrinterProtocol.IPP_PCLM,
        PrinterProtocol.IPP_JPEG,
        PrinterProtocol.IPP_USB,
        PrinterProtocol.PCL_RASTER
    )
    override val supportedModelsSummary = "HP Smart Tank 589, 580, 500, DeskJet, Envy, LaserJet (IPPS/IPP, PCLm, PWG, URF, IPP-USB, PCL)"

    override fun supports(printer: DiscoveredPrinter): Boolean {
        val isHpName = printer.model.contains("Smart Tank", ignoreCase = true) ||
            printer.name.contains("Smart Tank", ignoreCase = true) ||
            printer.model.contains("HP", ignoreCase = true) ||
            printer.model.contains("589", ignoreCase = true) ||
            printer.usbVendorId == UsbPrinterManager.VENDOR_HP
        return isHpName && printer.protocol in supportedProtocols
    }

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        if (printer.transport == PrinterTransport.USB_OTG) {
            return if (printer.protocol == PrinterProtocol.IPP_USB) {
                dispatchIppOverUsb(usbPrinterManager, printer, jobName, pages, settings, "HP Smart Tank", onStatus)
            } else {
                val device = usbPrinterManager.findUsbDeviceByName(printer.usbDeviceName)
                    ?: return DriverPrintResult(false, "HP USB PCL", recoverable = true, message = "HP USB printer disconnected.")
                if (!usbPrinterManager.hasPermission(device) && !usbPrinterManager.requestUsbPermission(device)) {
                    return DriverPrintResult(false, "HP USB PCL", message = "USB permission denied.")
                }
                onStatus("Encoding PCL Raster for HP USB...", 0.30f)
                val pclBytes = RasterEncoders.encodePclRaster(pages, settings.quality.dpi.coerceAtMost(300))
                val res = usbPrinterManager.sendRawBulkData(device, pclBytes) { p ->
                    onStatus("USB PCL transfer ${(p * 100).toInt()}%...", 0.35f + p * 0.65f)
                }
                DriverPrintResult(res.success, "HP USB PCL Raster", recoverable = !res.success, message = res.message)
            }
        }

        onStatus("Encoding ${printer.protocol.label} for HP printer...", 0.25f)
        val (mime, payload) = encodeForIppProtocol(printer.protocol, pages, settings)
        onStatus("Transmitting $mime via ${if (printer.useTls) "IPPS" else "IPP"} to ${printer.hostAddress}...", 0.45f)
        val res = ippClient.sendPrintJob(
            host = printer.hostAddress,
            port = printer.port,
            resourcePath = printer.resourcePath,
            useTls = printer.useTls,
            jobName = jobName,
            documentFormat = mime,
            documentBytes = payload,
            settings = settings,
            onProgress = { p -> onStatus("Sending to HP printer (${(p * 100).toInt()}%)...", 0.45f + p * 0.55f) }
        )
        return DriverPrintResult(res.success, "HP IPP 2.0 ($mime)", res.jobId, res.recoverable, res.message)
    }
}

/**
 * Canon PIXMA / MAXIFY / imageCLASS Driver Module (IPP/IPPS URF, PDF, PWG Raster, PCLm, IPP-USB).
 */
class CanonPrintDriver(
    private val ippClient: IppClient,
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "canon_driver"
    override val displayName = "Canon PIXMA / MAXIFY / imageCLASS Driver"
    override val supportedProtocols = setOf(
        PrinterProtocol.IPP_PDF,
        PrinterProtocol.IPP_URF,
        PrinterProtocol.IPP_PWG_RASTER,
        PrinterProtocol.IPP_PCLM,
        PrinterProtocol.IPP_JPEG,
        PrinterProtocol.IPP_USB,
        PrinterProtocol.PCL_RASTER
    )
    override val supportedModelsSummary = "Canon PIXMA G-Series, MAXIFY, imageCLASS (IPPS/IPP URF/PDF/PWG/PCLm & IPP-USB)"

    override fun supports(printer: DiscoveredPrinter): Boolean {
        val isCanon = printer.model.contains("Canon", ignoreCase = true) ||
            printer.name.contains("Canon", ignoreCase = true) ||
            printer.usbVendorId == UsbPrinterManager.VENDOR_CANON
        return isCanon && printer.protocol in supportedProtocols
    }

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        if (printer.transport == PrinterTransport.USB_OTG) {
            return if (printer.protocol == PrinterProtocol.IPP_USB) {
                dispatchIppOverUsb(usbPrinterManager, printer, jobName, pages, settings, "Canon", onStatus)
            } else {
                PclRasterDriver(usbPrinterManager).printPages(context, printer, jobName, pages, settings, onStatus)
            }
        }
        onStatus("Encoding ${printer.protocol.label} for Canon...", 0.25f)
        val (mime, payload) = encodeForIppProtocol(printer.protocol, pages, settings)
        val res = ippClient.sendPrintJob(
            host = printer.hostAddress,
            port = printer.port,
            resourcePath = printer.resourcePath,
            useTls = printer.useTls,
            jobName = jobName,
            documentFormat = mime,
            documentBytes = payload,
            settings = settings,
            onProgress = { p -> onStatus("Sending to Canon (${(p * 100).toInt()}%)...", 0.4f + p * 0.6f) }
        )
        return DriverPrintResult(res.success, "Canon IPP ($mime)", res.jobId, res.recoverable, res.message)
    }
}

/**
 * Brother HL / DCP / MFC Driver Module (IPP/IPPS PDF/PWG/URF/PCLm, IPP-USB, Raw TCP 9100 PCL).
 */
class BrotherPrintDriver(
    private val ippClient: IppClient,
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "brother_driver"
    override val displayName = "Brother HL / DCP / MFC Driver"
    override val supportedProtocols = setOf(
        PrinterProtocol.IPP_PDF,
        PrinterProtocol.IPP_PWG_RASTER,
        PrinterProtocol.IPP_URF,
        PrinterProtocol.IPP_PCLM,
        PrinterProtocol.IPP_JPEG,
        PrinterProtocol.IPP_USB,
        PrinterProtocol.PCL_RASTER
    )
    override val supportedModelsSummary = "Brother HL, DCP, MFC InkBenefit & Laser (IPPS/IPP, IPP-USB, PCL/9100)"

    override fun supports(printer: DiscoveredPrinter): Boolean {
        val isBrother = printer.model.contains("Brother", ignoreCase = true) ||
            printer.name.contains("Brother", ignoreCase = true) ||
            printer.usbVendorId == UsbPrinterManager.VENDOR_BROTHER
        return isBrother && printer.protocol in supportedProtocols
    }

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        if (printer.transport == PrinterTransport.USB_OTG) {
            return if (printer.protocol == PrinterProtocol.IPP_USB) {
                dispatchIppOverUsb(usbPrinterManager, printer, jobName, pages, settings, "Brother", onStatus)
            } else {
                PclRasterDriver(usbPrinterManager).printPages(context, printer, jobName, pages, settings, onStatus)
            }
        }
        if (printer.transport == PrinterTransport.RAW_TCP) {
            return PclRasterDriver(usbPrinterManager).printPages(context, printer, jobName, pages, settings, onStatus)
        }
        onStatus("Encoding ${printer.protocol.label} for Brother...", 0.25f)
        val (mime, payload) = encodeForIppProtocol(printer.protocol, pages, settings)
        val res = ippClient.sendPrintJob(
            host = printer.hostAddress,
            port = printer.port,
            resourcePath = printer.resourcePath,
            useTls = printer.useTls,
            jobName = jobName,
            documentFormat = mime,
            documentBytes = payload,
            settings = settings,
            onProgress = { p -> onStatus("Sending to Brother (${(p * 100).toInt()}%)...", 0.4f + p * 0.6f) }
        )
        return DriverPrintResult(res.success, "Brother IPP ($mime)", res.jobId, res.recoverable, res.message)
    }
}

/**
 * Standard IPP Everywhere / IPPS Driver (PDF, PWG Raster, Apple URF, PCLm, JPEG).
 */
class GenericIppEverywhereDriver(
    private val ippClient: IppClient,
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "generic_ipp"
    override val displayName = "Native IPP/IPPS Everywhere Driver"
    override val supportedProtocols = setOf(
        PrinterProtocol.IPP_PDF,
        PrinterProtocol.IPP_PWG_RASTER,
        PrinterProtocol.IPP_URF,
        PrinterProtocol.IPP_PCLM,
        PrinterProtocol.IPP_JPEG,
        PrinterProtocol.IPP_USB
    )
    override val supportedModelsSummary = "All IPP Everywhere / AirPrint / Mopria-protocol Wi-Fi & IPP-USB printers"

    override fun supports(printer: DiscoveredPrinter): Boolean = printer.protocol in supportedProtocols

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        if (printer.transport == PrinterTransport.USB_OTG) {
            return dispatchIppOverUsb(usbPrinterManager, printer, jobName, pages, settings, "IPP-USB", onStatus)
        }
        onStatus("Building IPP print stream...", 0.25f)
        val (mime, payload) = encodeForIppProtocol(printer.protocol, pages, settings)
        val res = ippClient.sendPrintJob(
            host = printer.hostAddress,
            port = printer.port,
            resourcePath = printer.resourcePath,
            useTls = printer.useTls,
            jobName = jobName,
            documentFormat = mime,
            documentBytes = payload,
            settings = settings,
            onProgress = { p -> onStatus("Sending IPP job (${(p * 100).toInt()}%)...", 0.35f + p * 0.65f) }
        )
        return DriverPrintResult(res.success, "Native IPP (${if (printer.useTls) "TLS/" else ""}$mime)", res.jobId, res.recoverable, res.message)
    }
}

/**
 * PCL 3/5/6 Raster Driver for USB OTG and Raw TCP 9100 network printers.
 */
class PclRasterDriver(
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "pcl_raster"
    override val displayName = "PCL 3/5/6 Raster Driver"
    override val supportedProtocols = setOf(PrinterProtocol.PCL_RASTER)
    override val supportedModelsSummary = "HP, Brother, Canon PCL-compatible USB & TCP/9100 printers"

    override fun supports(printer: DiscoveredPrinter): Boolean = printer.protocol == PrinterProtocol.PCL_RASTER

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        onStatus("Rasterizing pages into PCL commands...", 0.25f)
        val pclBytes = RasterEncoders.encodePclRaster(pages, settings.quality.dpi.coerceAtMost(300))
        return if (printer.transport == PrinterTransport.USB_OTG) {
            val device = usbPrinterManager.findUsbDeviceByName(printer.usbDeviceName)
                ?: return DriverPrintResult(false, "USB PCL", recoverable = true, message = "USB printer disconnected.")
            if (!usbPrinterManager.hasPermission(device) && !usbPrinterManager.requestUsbPermission(device)) {
                return DriverPrintResult(false, "USB PCL", message = "USB permission denied.")
            }
            val res = usbPrinterManager.sendRawBulkData(device, pclBytes) { p ->
                onStatus("Sending USB PCL (${(p * 100).toInt()}%)...", 0.3f + p * 0.7f)
            }
            DriverPrintResult(res.success, "USB PCL Raster", recoverable = !res.success, message = res.message)
        } else {
            sendRawTcpSocket(printer.hostAddress, printer.port, pclBytes, "Raw TCP/9100 PCL", onStatus)
        }
    }
}

/**
 * Epson ESC/P-R Raster Driver for compatible Epson EcoTank / InkTank printers.
 */
class EscPrDriver(
    private val usbPrinterManager: UsbPrinterManager
) : PrinterDriver {

    override val driverId = "epson_escpr"
    override val displayName = "Epson ESC/P-R Driver"
    override val supportedProtocols = setOf(PrinterProtocol.ESC_PR)
    override val supportedModelsSummary = "Epson EcoTank / InkTank / WorkForce ESC/P-R USB & TCP/9100 printers"

    override fun supports(printer: DiscoveredPrinter): Boolean = printer.protocol == PrinterProtocol.ESC_PR

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        onStatus("Encoding ESC/P-R raster stream...", 0.25f)
        val bytes = RasterEncoders.encodeEscPr(pages, settings.quality.dpi.coerceAtMost(300))
        return if (printer.transport == PrinterTransport.USB_OTG) {
            val device = usbPrinterManager.findUsbDeviceByName(printer.usbDeviceName)
                ?: return DriverPrintResult(false, "USB ESC/P-R", recoverable = true, message = "USB printer disconnected.")
            if (!usbPrinterManager.hasPermission(device) && !usbPrinterManager.requestUsbPermission(device)) {
                return DriverPrintResult(false, "USB ESC/P-R", message = "USB permission denied.")
            }
            val res = usbPrinterManager.sendRawBulkData(device, bytes) { p ->
                onStatus("Sending USB ESC/P-R (${(p * 100).toInt()}%)...", 0.3f + p * 0.7f)
            }
            DriverPrintResult(res.success, "USB ESC/P-R", recoverable = !res.success, message = res.message)
        } else {
            sendRawTcpSocket(printer.hostAddress, printer.port, bytes, "Raw TCP/9100 ESC/P-R", onStatus)
        }
    }
}

/**
 * Built-in Android Print Framework driver hosted inside GOPI PRINT using native PrintManager.
 */
class AndroidPrintFrameworkDriver : PrinterDriver {

    override val driverId = "android_print_framework"
    override val displayName = "Android Native Print Framework"
    override val supportedProtocols = setOf(PrinterProtocol.ANDROID_FRAMEWORK)
    override val supportedModelsSummary = "Built-in Android Print Spooler & Save-as-PDF pipeline"

    override fun supports(printer: DiscoveredPrinter): Boolean =
        printer.transport == PrinterTransport.ANDROID_PRINT || printer.protocol == PrinterProtocol.ANDROID_FRAMEWORK

    override suspend fun printPages(
        context: Context,
        printer: DiscoveredPrinter,
        jobName: String,
        pages: List<Bitmap>,
        settings: PrintSettings,
        onStatus: (String, Float) -> Unit
    ): DriverPrintResult {
        onStatus("Generating print-ready PDF for Android Print Framework...", 0.4f)
        val pdfBytes = withContext(Dispatchers.IO) {
            RasterEncoders.buildPrintPdfFromBitmaps(pages, settings)
        }
        return withContext(Dispatchers.Main) {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: return@withContext DriverPrintResult(false, "Android Print Framework", message = "Android PrintManager service unavailable.")

            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder("$jobName.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(pages.size)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pageRanges: Array<out PageRange>,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    try {
                        FileOutputStream(destination.fileDescriptor).use { out ->
                            out.write(pdfBytes)
                            out.flush()
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.message)
                    }
                }
            }

            val attrs = PrintAttributes.Builder()
                .setColorMode(
                    if (settings.colorMode == com.example.data.model.ColorMode.COLOR)
                        PrintAttributes.COLOR_MODE_COLOR else PrintAttributes.COLOR_MODE_MONOCHROME
                )
                .build()

            onStatus("Handed off to Android native Print Spooler.", 1f)
            printManager.print("EASY PRINT - $jobName", adapter, attrs)
            DriverPrintResult(
                success = true,
                protocolUsed = "Android Print Framework",
                message = "Opened native Android Print Spooler for $jobName (${pages.size} page(s))."
            )
        }
    }
}

private suspend fun sendRawTcpSocket(
    host: String,
    port: Int,
    payload: ByteArray,
    protocolLabel: String,
    onStatus: (String, Float) -> Unit
): DriverPrintResult = withContext(Dispatchers.IO) {
    try {
        onStatus("Connecting to $host:$port...", 0.35f)
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 8000)
            val out = socket.getOutputStream()
            var written = 0
            val chunk = 16 * 1024
            while (written < payload.size) {
                val len = minOf(chunk, payload.size - written)
                out.write(payload, written, len)
                written += len
                onStatus("Streaming $protocolLabel (${(written * 100) / payload.size}%)...", 0.35f + (written.toFloat() / payload.size) * 0.65f)
            }
            out.flush()
        }
        DriverPrintResult(true, protocolLabel, message = "Sent ${payload.size / 1024} KB directly to $host:$port.")
    } catch (e: Exception) {
        DriverPrintResult(
            success = false,
            protocolUsed = protocolLabel,
            recoverable = e is java.net.SocketTimeoutException || e is java.net.ConnectException,
            message = "TCP $port print failed: ${e.message ?: e.javaClass.simpleName}"
        )
    }
}
