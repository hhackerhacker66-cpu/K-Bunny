package com.example.engine.scanner

import android.util.Xml
import com.example.data.local.LocalStorageManager
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredScanner
import com.example.data.model.ScanJobSettings
import com.example.data.model.ScannerProtocol
import com.example.engine.ipp.IppClient
import com.example.engine.usb.UsbPrinterManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets

/**
 * Direct eSCL / AirScan Network & IPP-USB Multifunction Scanner Engine.
 * Communicates directly with compatible printers (including HP Smart Tank 589) via
 * /eSCL/ScannerCapabilities, POST /eSCL/ScanJobs, and GET <Location>/NextDocument.
 * Zero third-party scanner apps. Never returns fake scan output.
 */
class EsclScannerEngine(
    private val storage: LocalStorageManager,
    private val usbPrinterManager: UsbPrinterManager
) {
    private val httpClient = IppClient.buildLocalPrinterHttpClient(timeoutSeconds = 20L)

    data class EsclScanResult(
        val success: Boolean,
        val scannedFile: File? = null,
        val mimeType: String = "image/jpeg",
        val message: String
    )

    data class ParsedCapabilities(
        val dpis: List<Int>,
        val colorModes: List<ColorMode>,
        val supportsAdf: Boolean,
        val maxWidthInches: Float,
        val maxHeightInches: Float
    )

    /**
     * Tries common eSCL base URLs on a printer host (HP Smart Tank 589 uses :8080/eSCL and :443/eSCL).
     */
    suspend fun discoverEsclOnHost(host: String, displayName: String): DiscoveredScanner? {
        val candidates = listOf(
            "http://$host:8080/eSCL",
            "https://$host:443/eSCL",
            "http://$host:80/eSCL"
        )
        for (baseUrl in candidates) {
            val found = probeScanner(host, baseUrl, displayName)
            if (found != null) return found
        }
        return null
    }

    suspend fun probeScanner(
        host: String,
        baseUrl: String,
        displayName: String
    ): DiscoveredScanner? = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val capUrl = "$cleanBase/ScannerCapabilities"
        runCatching {
            val req = Request.Builder().url(capUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val xml = resp.body?.string().orEmpty()
                if (!xml.contains("ScannerCapabilities", ignoreCase = true)) return@runCatching null
                val parsed = parseCapabilitiesXml(xml)
                DiscoveredScanner(
                    id = "escl:$host",
                    name = displayName.ifBlank { "eSCL Scanner ($host)" },
                    hostAddress = host,
                    baseUrl = cleanBase,
                    protocol = ScannerProtocol.ESCL_WIFI,
                    isUsb = false,
                    supportedDpis = parsed.dpis.ifEmpty { listOf(150, 200, 300, 600) },
                    supportedColorModes = parsed.colorModes.ifEmpty {
                        listOf(ColorMode.COLOR, ColorMode.GRAYSCALE, ColorMode.BLACK_AND_WHITE)
                    },
                    supportsAdf = parsed.supportsAdf,
                    maxWidthInches = parsed.maxWidthInches,
                    maxHeightInches = parsed.maxHeightInches,
                    isCompatible = true,
                    compatibilityMessage = "Native eSCL/AirScan verified at $cleanBase"
                )
            }
        }.getOrNull()
    }

    /**
     * Executes a real scan job on the selected eSCL network or IPP-USB scanner and saves
     * the received image/PDF directly to mobile app storage.
     */
    suspend fun executeScan(
        scanner: DiscoveredScanner,
        settings: ScanJobSettings,
        onStatus: (String) -> Unit = {}
    ): EsclScanResult = withContext(Dispatchers.IO) {
        if (!scanner.isCompatible) {
            return@withContext EsclScanResult(
                success = false,
                message = scanner.compatibilityMessage.ifBlank {
                    "This scanner model is not compatible with eSCL/AirScan or IPP-USB scanning."
                }
            )
        }

        if (scanner.isUsb) {
            return@withContext executeUsbEsclScan(scanner, settings, onStatus)
        }

        val scanXml = buildScanSettingsXml(settings)
        val cleanBase = scanner.baseUrl.trimEnd('/')
        try {
            onStatus("Sending eSCL ScanJobs request to ${scanner.name}...")
            val postReq = Request.Builder()
                .url("$cleanBase/ScanJobs")
                .post(scanXml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()

            val jobLocation = httpClient.newCall(postReq).execute().use { resp ->
                if (resp.code !in 200..299) {
                    return@withContext EsclScanResult(
                        success = false,
                        message = "Scanner rejected ScanJob (HTTP ${resp.code} ${resp.message}). Check scanner lid/paper."
                    )
                }
                resp.header("Location")
            } ?: return@withContext EsclScanResult(
                success = false,
                message = "Scanner accepted request but returned no Job Location header."
            )

            val docUrl = when {
                jobLocation.startsWith("http://") || jobLocation.startsWith("https://") ->
                    "${jobLocation.trimEnd('/')}/NextDocument"
                jobLocation.startsWith("/") -> {
                    val origin = cleanBase.substringBefore("/eSCL")
                    "$origin${jobLocation.trimEnd('/')}/NextDocument"
                }
                else -> "$cleanBase/$jobLocation/NextDocument"
            }

            onStatus("Scanner warm-up & acquiring page at ${settings.resolutionDpi} DPI...")
            var attempts = 0
            while (attempts < 15) {
                attempts++
                val getReq = Request.Builder().url(docUrl).get().build()
                httpClient.newCall(getReq).execute().use { docResp ->
                    when (docResp.code) {
                        200 -> {
                            val contentType = docResp.header("Content-Type") ?: settings.formatMime
                            val ext = if (contentType.contains("pdf", ignoreCase = true)) "pdf" else "jpg"
                            val outFile = storage.createTimestampedFile(storage.scansDir, "printer_scan", ext)
                            onStatus("Receiving scanned document directly into GOPI PRINT...")
                            docResp.body?.byteStream()?.use { input ->
                                FileOutputStream(outFile).use { output ->
                                    input.copyTo(output)
                                }
                            } ?: return@withContext EsclScanResult(false, message = "Empty document stream from scanner.")

                            return@withContext EsclScanResult(
                                success = true,
                                scannedFile = outFile,
                                mimeType = contentType,
                                message = "Scanned ${outFile.length() / 1024} KB directly from ${scanner.name}."
                            )
                        }
                        503 -> {
                            onStatus("Scanner busy / warming lamp (attempt $attempts/15)...")
                            delay(1500)
                        }
                        404 -> {
                            return@withContext EsclScanResult(
                                success = false,
                                message = "No document available in scanner tray (HTTP 404)."
                            )
                        }
                        else -> {
                            return@withContext EsclScanResult(
                                success = false,
                                message = "Scanner transfer failed (HTTP ${docResp.code} ${docResp.message})."
                            )
                        }
                    }
                }
            }
            EsclScanResult(false, message = "Timed out waiting for scanner to deliver page.")
        } catch (e: Exception) {
            EsclScanResult(
                success = false,
                message = "Scanner network error: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private suspend fun executeUsbEsclScan(
        scanner: DiscoveredScanner,
        settings: ScanJobSettings,
        onStatus: (String) -> Unit
    ): EsclScanResult {
        val device = usbPrinterManager.findUsbDeviceByName(scanner.usbDeviceName)
            ?: return EsclScanResult(false, message = "USB scanner disconnected. Reconnect USB OTG cable.")
        if (!usbPrinterManager.hasPermission(device)) {
            val granted = usbPrinterManager.requestUsbPermission(device)
            if (!granted) {
                return EsclScanResult(false, message = "USB permission denied for ${scanner.name}.")
            }
        }
        onStatus("Sending eSCL ScanJob over IPP-USB to ${scanner.name}...")
        val xmlBytes = buildScanSettingsXml(settings).toByteArray(StandardCharsets.UTF_8)
        val postRes = usbPrinterManager.sendHttpOverIppUsb(
            device = device,
            method = "POST",
            path = "/eSCL/ScanJobs",
            contentType = "text/xml; charset=utf-8",
            body = xmlBytes
        )
        if (!postRes.success) {
            return EsclScanResult(false, message = postRes.message)
        }
        val headerStr = String(postRes.responseBytes, StandardCharsets.US_ASCII)
        val locationLine = headerStr.lines().firstOrNull { it.startsWith("Location:", ignoreCase = true) }
        val jobPath = locationLine?.substringAfter(":")?.trim()
            ?.removePrefix("http://localhost")
            ?.removePrefix("http://127.0.0.1")
            ?: return EsclScanResult(
                false,
                message = "USB scanner did not return an eSCL Job Location. Verify this model supports eSCL-over-USB or use Wi-Fi eSCL."
            )

        onStatus("Reading scanned document over USB Bulk-IN...")
        val docRes = usbPrinterManager.sendHttpOverIppUsb(
            device = device,
            method = "GET",
            path = "${jobPath.trimEnd('/')}/NextDocument",
            contentType = null,
            body = ByteArray(0)
        )
        if (!docRes.success || docRes.responseBytes.isEmpty()) {
            return EsclScanResult(false, message = docRes.message)
        }
        val sepIndex = findHttpBodyOffset(docRes.responseBytes)
        if (sepIndex < 0 || sepIndex >= docRes.responseBytes.size) {
            return EsclScanResult(false, message = "Invalid HTTP response from USB scanner.")
        }
        val ext = if (settings.formatMime.contains("pdf")) "pdf" else "jpg"
        val outFile = storage.createTimestampedFile(storage.scansDir, "usb_scan", ext)
        FileOutputStream(outFile).use { out ->
            out.write(docRes.responseBytes, sepIndex, docRes.responseBytes.size - sepIndex)
        }
        return EsclScanResult(
            success = true,
            scannedFile = outFile,
            mimeType = settings.formatMime,
            message = "USB scan saved directly (${outFile.length() / 1024} KB)."
        )
    }

    fun buildScanSettingsXml(settings: ScanJobSettings): String {
        // eSCL dimensions are in 1/300th of an inch (ThreeHundredthsOfInches)
        val width300 = ((settings.paperSize.widthMm / 25.4f) * 300f).toInt().coerceIn(600, 2550)
        val height300 = ((settings.paperSize.heightMm / 25.4f) * 300f).toInt().coerceIn(600, 3508)
        val inputSource = if (settings.useAdf) "Feeder" else "Platen"
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <scan:ScanSettings xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm" xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03">
                <pwg:Version>2.0</pwg:Version>
                <scan:Intent>Document</scan:Intent>
                <pwg:ScanRegions>
                    <pwg:ScanRegion>
                        <pwg:Height>$height300</pwg:Height>
                        <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>
                        <pwg:Width>$width300</pwg:Width>
                        <pwg:XOffset>0</pwg:XOffset>
                        <pwg:YOffset>0</pwg:YOffset>
                    </pwg:ScanRegion>
                </pwg:ScanRegions>
                <pwg:InputSource>$inputSource</pwg:InputSource>
                <scan:ColorMode>${settings.colorMode.esclValue}</scan:ColorMode>
                <scan:XResolution>${settings.resolutionDpi}</scan:XResolution>
                <scan:YResolution>${settings.resolutionDpi}</scan:YResolution>
                <pwg:DocumentFormat>${settings.formatMime}</pwg:DocumentFormat>
            </scan:ScanSettings>
        """.trimIndent()
    }

    fun parseCapabilitiesXml(xml: String): ParsedCapabilities {
        val dpis = linkedSetOf<Int>()
        val colorModes = linkedSetOf<ColorMode>()
        var supportsAdf = false
        var maxWidth = 8.5f
        var maxHeight = 11.7f

        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var currentTag = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.substringAfter(":")
                        if (currentTag.equals("Adf", ignoreCase = true)) {
                            supportsAdf = true
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "XResolution" -> text.toIntOrNull()?.let { if (it in 75..1200) dpis.add(it) }
                                "ColorMode" -> when (text) {
                                    "RGB24" -> colorModes.add(ColorMode.COLOR)
                                    "Grayscale8" -> colorModes.add(ColorMode.GRAYSCALE)
                                    "BlackAndWhite1" -> colorModes.add(ColorMode.BLACK_AND_WHITE)
                                }
                                "MaxWidth" -> text.toIntOrNull()?.let { maxWidth = it / 300f }
                                "MaxHeight" -> text.toIntOrNull()?.let { maxHeight = it / 300f }
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return ParsedCapabilities(
            dpis = dpis.sorted(),
            colorModes = colorModes.toList(),
            supportsAdf = supportsAdf,
            maxWidthInches = maxWidth,
            maxHeightInches = maxHeight
        )
    }

    private fun findHttpBodyOffset(bytes: ByteArray): Int {
        for (i in 0 until bytes.size - 3) {
            if (bytes[i] == 13.toByte() && bytes[i + 1] == 10.toByte() &&
                bytes[i + 2] == 13.toByte() && bytes[i + 3] == 10.toByte()
            ) {
                return i + 4
            }
        }
        return -1
    }
}
