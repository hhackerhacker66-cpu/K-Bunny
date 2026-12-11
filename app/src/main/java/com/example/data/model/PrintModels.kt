package com.example.data.model

import androidx.compose.ui.graphics.Color

enum class ConnectionStatus(val label: String) {
    CONNECTED("Connected"),
    DISCONNECTED("Disconnected"),
    SEARCHING("Searching")
}

enum class PrinterTransport(val label: String) {
    WIFI_IPP("Wi-Fi / LAN (IPP/IPPS)"),
    WIFI_DIRECT("Wi-Fi Direct"),
    RAW_TCP("Network Raw (9100)"),
    USB_OTG("USB OTG / Cable"),
    ANDROID_PRINT("Android Print Framework")
}

enum class PrinterProtocol(val label: String) {
    IPP_PDF("IPP/IPPS (PDF)"),
    IPP_PWG_RASTER("IPP/IPPS (PWG Raster)"),
    IPP_URF("IPP/IPPS (Apple URF)"),
    IPP_PCLM("IPP/IPPS (PCLm)"),
    IPP_JPEG("IPP/IPPS (JPEG)"),
    IPP_USB("IPP-over-USB"),
    PCL_RASTER("PCL 3/5/6 Raster"),
    ESC_PR("Epson ESC/P-R"),
    ANDROID_FRAMEWORK("Android Native Print"),
    UNSUPPORTED("Unsupported Protocol")
}

enum class ScannerProtocol(val label: String) {
    ESCL_WIFI("eSCL / AirScan (Wi-Fi)"),
    ESCL_USB("eSCL-over-USB"),
    USB_VENDOR_SCAN("USB Multifunction Scan"),
    UNSUPPORTED("Not Supported")
}

enum class PaperSize(
    val label: String,
    val widthMm: Float,
    val heightMm: Float,
    val ippMediaName: String
) {
    A4("A4 (210×297 mm)", 210f, 297f, "iso_a4_210x297mm"),
    A5("A5 (148×210 mm)", 148f, 210f, "iso_a5_148x210mm"),
    A3("A3 (297×420 mm)", 297f, 420f, "iso_a3_297x420mm"),
    PHOTO_4X6("4×6 Photo (102×152 mm)", 101.6f, 152.4f, "na_index-4x6_4x6in"),
    PHOTO_5X7("5×7 Photo (127×178 mm)", 127f, 177.8f, "na_5x7_5x7in"),
    PHOTO_6X8("6×8 Photo (152×203 mm)", 152.4f, 203.2f, "na_6x8_6x8in"),
    LETTER("Letter (216×279 mm)", 215.9f, 279.4f, "na_letter_8.5x11in"),
    CUSTOM("Custom Size", 210f, 297f, "custom_min_210x297mm");

    val aspectRatio: Float get() = widthMm / heightMm
    val widthPoints: Int get() = ((widthMm / 25.4f) * 72f).toInt()
    val heightPoints: Int get() = ((heightMm / 25.4f) * 72f).toInt()
}

enum class PageOrientation(val label: String, val ippValue: Int) {
    PORTRAIT("Portrait", 3),
    LANDSCAPE("Landscape", 4)
}

enum class ColorMode(val label: String, val ippValue: String, val esclValue: String) {
    COLOR("Colour", "color", "RGB24"),
    GRAYSCALE("Grayscale", "monochrome", "Grayscale8"),
    BLACK_AND_WHITE("Black & White", "bi-level", "BlackAndWhite1")
}

enum class PrintQuality(val label: String, val dpi: Int, val ippValue: Int) {
    DRAFT("Draft (150 DPI)", 150, 3),
    NORMAL("Normal (300 DPI)", 300, 4),
    HIGH("High (600 DPI)", 600, 5)
}

enum class MarginPreset(val label: String, val marginMm: Float) {
    BORDERLESS("Borderless (0 mm)", 0f),
    NARROW("Narrow (5 mm)", 5f),
    STANDARD("Standard (12 mm)", 12f)
}

enum class ScaleMode(val label: String) {
    FIT_TO_PAGE("Fit to Page"),
    ACTUAL_SIZE("Actual Size"),
    FILL_PAGE("Fill Page")
}

enum class DuplexMode(val label: String, val ippValue: String) {
    SINGLE_SIDED("Single-Sided", "one-sided"),
    DUPLEX_LONG_EDGE("Duplex (Long Edge)", "two-sided-long-edge"),
    DUPLEX_SHORT_EDGE("Duplex (Short Edge)", "two-sided-short-edge")
}

enum class PhotoAlignment(val label: String) {
    CENTER("Center"),
    TOP_LEFT("Top-Left"),
    TOP_CENTER("Top-Center"),
    BOTTOM_CENTER("Bottom-Center")
}

enum class PrintJobStatus(val label: String) {
    SCHEDULED("Scheduled"),
    QUEUED("Queued"),
    PAUSED("Paused"),
    PREPARING("Preparing"),
    RASTERIZING("Rasterizing"),
    CONNECTING("Connecting"),
    PRINTING("Printing"),
    RETRYING("Retrying"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class ProjectType(val label: String) {
    PHOTO("Photo Studio"),
    PASSPORT("Passport Sheet"),
    ID_CARD("ID Card"),
    DOC_SCAN("Camera Scan"),
    PRINTER_SCAN("Printer Scan"),
    PHOTOCOPY("Photocopy"),
    PRINTABLE_FORM("Printable Form"),
    PDF_DOC("PDF Document")
}

enum class AppThemeMode(val label: String) {
    CLASSIC("Classic"),
    DARK("Dark Premium"),
    COLORFUL("Colorful"),
    LIGHT("Light Studio"),
    BLUE("Blueprint Blue"),
    GREEN("Emerald Studio"),
    CUSTOM("Custom Accent")
}

data class InkSupplyInfo(
    val name: String,
    val levelPercent: Int, // 0..100, or -1 if unknown
    val lowThreshold: Int = 15
) {
    val isLow: Boolean get() = levelPercent in 0..lowThreshold
}

data class PrintSettings(
    val paperSize: PaperSize = PaperSize.A4,
    val customWidthMm: Float = 210f,
    val customHeightMm: Float = 297f,
    val orientation: PageOrientation = PageOrientation.PORTRAIT,
    val colorMode: ColorMode = ColorMode.COLOR,
    val quality: PrintQuality = PrintQuality.NORMAL,
    val margins: MarginPreset = MarginPreset.NARROW,
    val borderless: Boolean = false,
    val duplexMode: DuplexMode = DuplexMode.SINGLE_SIDED,
    val scaleMode: ScaleMode = ScaleMode.FIT_TO_PAGE,
    val photoAlignment: PhotoAlignment = PhotoAlignment.CENTER,
    val photosPerSheet: Int = 1, // 1, 2, 4, 6
    val copies: Int = 1,
    val pageRange: String = "All",
    val rotationDegrees: Int = 0,
    val cropToFill: Boolean = false
) {
    val effectiveWidthMm: Float
        get() = if (paperSize == PaperSize.CUSTOM) customWidthMm.coerceIn(50f, 450f) else paperSize.widthMm

    val effectiveHeightMm: Float
        get() = if (paperSize == PaperSize.CUSTOM) customHeightMm.coerceIn(50f, 650f) else paperSize.heightMm

    val effectiveMarginMm: Float
        get() = if (borderless) 0f else margins.marginMm
}

data class PrinterCapabilities(
    val makeAndModel: String = "",
    val printerState: String = "Unknown",
    val stateReasons: List<String> = emptyList(),
    val supportedFormats: List<String> = emptyList(),
    val supportedMedia: List<String> = emptyList(),
    val mediaReady: List<String> = emptyList(),
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val supportsBorderless: Boolean = false,
    val maxCopies: Int = 99,
    val supportsEsclScan: Boolean = false,
    val ieee1284DeviceId: String = "",
    val detectedDriverId: String = "generic_ipp",
    val compatibilityNote: String = "",
    val inkSupplies: List<InkSupplyInfo> = emptyList(),
    val lowPaperWarning: Boolean = false,
    val lowInkWarning: Boolean = false
) {
    fun detectedPaperSize(): PaperSize? {
        val sample = (mediaReady + supportedMedia).firstOrNull()?.lowercase().orEmpty()
        return when {
            sample.contains("a4") -> PaperSize.A4
            sample.contains("a5") -> PaperSize.A5
            sample.contains("a3") -> PaperSize.A3
            sample.contains("4x6") -> PaperSize.PHOTO_4X6
            sample.contains("5x7") -> PaperSize.PHOTO_5X7
            sample.contains("letter") -> PaperSize.LETTER
            else -> null
        }
    }
}

data class DiscoveredPrinter(
    val id: String,
    val name: String,
    val model: String,
    val transport: PrinterTransport,
    val protocol: PrinterProtocol,
    val hostAddress: String = "",
    val port: Int = 631,
    val resourcePath: String = "/ipp/print",
    val useTls: Boolean = false,
    val usbVendorId: Int = 0,
    val usbProductId: Int = 0,
    val usbDeviceName: String = "",
    val isOnline: Boolean = false,
    val lastConnectedAt: Long = 0L,
    val supportsScanning: Boolean = false,
    val scannerProtocol: ScannerProtocol = ScannerProtocol.UNSUPPORTED,
    val scannerBaseUrl: String = "",
    val driverId: String = "",
    val capabilities: PrinterCapabilities = PrinterCapabilities(),
    val isCompatible: Boolean = true,
    val incompatibilityReason: String = ""
)

data class DiscoveredScanner(
    val id: String,
    val name: String,
    val hostAddress: String,
    val baseUrl: String,
    val protocol: ScannerProtocol,
    val isUsb: Boolean = false,
    val usbDeviceName: String = "",
    val supportedDpis: List<Int> = listOf(150, 200, 300, 600),
    val supportedColorModes: List<ColorMode> = listOf(
        ColorMode.COLOR,
        ColorMode.GRAYSCALE,
        ColorMode.BLACK_AND_WHITE
    ),
    val supportsAdf: Boolean = false,
    val maxWidthInches: Float = 8.5f,
    val maxHeightInches: Float = 11.7f,
    val isCompatible: Boolean = true,
    val compatibilityMessage: String = ""
)

data class ScanJobSettings(
    val resolutionDpi: Int = 300,
    val colorMode: ColorMode = ColorMode.COLOR,
    val paperSize: PaperSize = PaperSize.A4,
    val useAdf: Boolean = false,
    val formatMime: String = "image/jpeg"
)

data class ActivePrintJob(
    val localId: Long,
    val documentName: String,
    val printerName: String,
    val printerTransport: PrinterTransport = PrinterTransport.WIFI_IPP,
    val protocolLabel: String,
    val totalPages: Int,
    val completedPages: Int = 0,
    val copies: Int,
    val status: PrintJobStatus,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val ippJobId: Int? = null,
    val scheduledAtMillis: Long? = null,
    val retryCount: Int = 0,
    val supportsPauseResume: Boolean = false
)

data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.CLASSIC,
    val customAccentArgb: Long = 0xFF0E7490,
    val languageCode: String = "en",
    val defaultPaperSize: PaperSize = PaperSize.A4,
    val defaultPrintQuality: PrintQuality = PrintQuality.NORMAL,
    val defaultPrinterId: String = "",
    val lastUsedPrinterId: String = "",
    val autoRetryRecoverable: Boolean = true,
    val duplicatePrintDetection: Boolean = true,
    val soundNotifications: Boolean = true,
    val printNotifications: Boolean = true,
    val scannerDefaultDpi: Int = 300,
    val scannerDefaultColorMode: ColorMode = ColorMode.COLOR,
    val autoClearTempFiles: Boolean = true,
    val privacyStrictOffline: Boolean = true,
    val autoPrintShopName: String = "",
    val autoPrintBwPagePrice: Double = 2.0,
    val autoPrintColorPagePrice: Double = 10.0,
    val autoPrintPassportPrice: Double = 50.0,
    val autoPrintIdCardPrice: Double = 30.0
) {
    val customAccentColor: Color get() = Color(customAccentArgb)
}
