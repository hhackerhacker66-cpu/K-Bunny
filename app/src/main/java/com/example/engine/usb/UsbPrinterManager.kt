package com.example.engine.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PrinterCapabilities
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.data.model.ScannerProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume

/**
 * Native Android USB Host API printer and scanner manager.
 * Supports:
 *  - USB Printer Class (0x07 / 0x01) unidirectional, bidirectional, and IPP-over-USB (protocol 0x04)
 *  - IEEE 1284 Device ID querying (MFG / MDL / CMD detection)
 *  - HP Smart Tank 589 (VID 0x03F0) IPP-USB & PCL3GUI inspection
 *  - Epson (VID 0x04B8), Canon (VID 0x04A9), Brother (VID 0x04F9) detection
 *  - Honest incompatibility reporting when a USB device uses an unsupported proprietary host-only protocol
 */
class UsbPrinterManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.aistudio.gopiprint.USB_PERMISSION"
        const val VENDOR_HP = 0x03F0
        const val VENDOR_EPSON = 0x04B8
        const val VENDOR_CANON = 0x04A9
        const val VENDOR_BROTHER = 0x04F9
        const val USB_PROTOCOL_IPP_USB = 0x04
    }

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    data class UsbEndpointSet(
        val usbInterface: UsbInterface,
        val bulkOut: UsbEndpoint?,
        val bulkIn: UsbEndpoint?,
        val isIppUsb: Boolean
    )

    data class UsbTransferResult(
        val success: Boolean,
        val bytesWritten: Int = 0,
        val responseBytes: ByteArray = ByteArray(0),
        val message: String
    )

    fun scanAttachedUsbPrinters(): List<DiscoveredPrinter> {
        val manager = usbManager ?: return emptyList()
        val results = mutableListOf<DiscoveredPrinter>()

        manager.deviceList.values.forEach { device ->
            val printerInterfaces = findPrinterInterfaces(device)
            if (printerInterfaces.isEmpty() && !isKnownPrinterVendor(device.vendorId)) {
                return@forEach
            }

            val hasIppUsb = printerInterfaces.any { it.isIppUsb }
            val hasBidirectional = printerInterfaces.any { it.bulkOut != null }
            val deviceIdStr = if (manager.hasPermission(device)) {
                readIeee1284DeviceId(device)
            } else {
                ""
            }
            val parsedMdl = extract1284Field(deviceIdStr, "MDL")
                ?: device.productName?.takeIf { it.isNotBlank() }
                ?: "USB Printer (VID:${hex4(device.vendorId)} PID:${hex4(device.productId)})"
            val parsedMfg = extract1284Field(deviceIdStr, "MFG")
                ?: device.manufacturerName?.takeIf { it.isNotBlank() }
                ?: vendorLabel(device.vendorId)
            val cmdStr = extract1284Field(deviceIdStr, "CMD").orEmpty()

            val isHp589 = device.vendorId == VENDOR_HP &&
                (parsedMdl.contains("Smart Tank 58", ignoreCase = true) ||
                    parsedMdl.contains("Smart Tank 5", ignoreCase = true) ||
                    parsedMdl.contains("589", ignoreCase = true))

            val (protocol, driverId, compatible, reason) = classifyUsbProtocol(
                vendorId = device.vendorId,
                model = parsedMdl,
                cmdString = cmdStr,
                hasIppUsb = hasIppUsb,
                hasBulkOut = hasBidirectional
            )

            val hasUsbScanInterface = hasIppUsb || hasVendorScanInterface(device)
            val scannerProto = when {
                hasIppUsb -> ScannerProtocol.ESCL_USB
                hasVendorScanInterface(device) -> ScannerProtocol.USB_VENDOR_SCAN
                else -> ScannerProtocol.UNSUPPORTED
            }

            results.add(
                DiscoveredPrinter(
                    id = "usb:${device.vendorId}:${device.productId}:${device.deviceName}",
                    name = if (parsedMdl.startsWith(parsedMfg, ignoreCase = true)) parsedMdl else "$parsedMfg $parsedMdl",
                    model = parsedMdl,
                    transport = PrinterTransport.USB_OTG,
                    protocol = protocol,
                    usbVendorId = device.vendorId,
                    usbProductId = device.productId,
                    usbDeviceName = device.deviceName,
                    isOnline = true,
                    supportsScanning = hasUsbScanInterface,
                    scannerProtocol = scannerProto,
                    driverId = if (isHp589) "hp_smart_tank_589" else driverId,
                    capabilities = PrinterCapabilities(
                        makeAndModel = "$parsedMfg $parsedMdl".trim(),
                        printerState = if (manager.hasPermission(device)) "USB Connected" else "USB Permission Needed",
                        supportedFormats = cmdStr.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        supportsEsclScan = hasIppUsb,
                        ieee1284DeviceId = deviceIdStr,
                        detectedDriverId = if (isHp589) "hp_smart_tank_589" else driverId,
                        compatibilityNote = if (compatible) {
                            buildString {
                                append("USB OTG detected (VID:${hex4(device.vendorId)} PID:${hex4(device.productId)})")
                                if (hasIppUsb) append(" • IPP-over-USB active")
                                if (cmdStr.isNotBlank()) append(" • CMD: $cmdStr")
                            }
                        } else {
                            reason
                        }
                    ),
                    isCompatible = compatible,
                    incompatibilityReason = reason
                )
            )
        }
        return results
    }

    fun scanAttachedUsbScanners(): List<DiscoveredScanner> {
        val manager = usbManager ?: return emptyList()
        val list = mutableListOf<DiscoveredScanner>()
        manager.deviceList.values.forEach { device ->
            val printerIfaces = findPrinterInterfaces(device)
            val hasIppUsb = printerIfaces.any { it.isIppUsb }
            val hasVendorScan = hasVendorScanInterface(device)
            if (hasIppUsb || hasVendorScan) {
                val name = device.productName?.takeIf { it.isNotBlank() }
                    ?: "${vendorLabel(device.vendorId)} USB Scanner"
                list.add(
                    DiscoveredScanner(
                        id = "usb-scan:${device.vendorId}:${device.productId}",
                        name = name,
                        hostAddress = "USB OTG (${device.deviceName})",
                        baseUrl = "usb://${device.deviceName}/eSCL",
                        protocol = if (hasIppUsb) ScannerProtocol.ESCL_USB else ScannerProtocol.USB_VENDOR_SCAN,
                        isUsb = true,
                        usbDeviceName = device.deviceName,
                        isCompatible = hasIppUsb,
                        compatibilityMessage = if (hasIppUsb) {
                            "USB eSCL/IPP-USB interface detected. Ready for direct scanning."
                        } else {
                            "USB vendor-specific scan interface detected (VID:${hex4(device.vendorId)}). " +
                                "This model does not expose IPP-USB/eSCL over USB. Connect via Wi-Fi / Wi-Fi Direct for eSCL AirScan."
                        }
                    )
                )
            }
        }
        return list
    }

    fun findUsbDeviceByName(deviceName: String): UsbDevice? {
        return usbManager?.deviceList?.values?.firstOrNull { it.deviceName == deviceName }
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager?.hasPermission(device) == true

    suspend fun requestUsbPermission(device: UsbDevice): Boolean {
        val manager = usbManager ?: return false
        if (manager.hasPermission(device)) return true

        return suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action == ACTION_USB_PERMISSION) {
                        runCatching { context.unregisterReceiver(this) }
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        if (cont.isActive) cont.resume(granted)
                    }
                }
            }
            val filter = IntentFilter(ACTION_USB_PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val pendingIntent = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
            manager.requestPermission(device, pendingIntent)

            cont.invokeOnCancellation {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    /**
     * Reads IEEE 1284 Device ID string via USB Printer Class control transfer.
     */
    fun readIeee1284DeviceId(device: UsbDevice): String {
        val manager = usbManager ?: return ""
        val conn = manager.openDevice(device) ?: return ""
        return try {
            val iface = findPrinterInterfaces(device).firstOrNull()?.usbInterface ?: return ""
            conn.claimInterface(iface, true)
            val buffer = ByteArray(1024)
            val received = conn.controlTransfer(
                0xA1, // Device-to-Host | Class | Interface
                0x00, // GET_DEVICE_ID
                0,
                iface.id shl 8,
                buffer,
                buffer.size,
                3000
            )
            conn.releaseInterface(iface)
            if (received > 2) {
                String(buffer, 2, received - 2, StandardCharsets.US_ASCII).trim()
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        } finally {
            conn.close()
        }
    }

    /**
     * Transmits raw binary payload (PCL / ESC/P-R / PDF) to a USB printer's Bulk-OUT endpoint.
     */
    suspend fun sendRawBulkData(
        device: UsbDevice,
        payload: ByteArray,
        onProgress: (Float) -> Unit = {}
    ): UsbTransferResult = withContext(Dispatchers.IO) {
        val manager = usbManager
            ?: return@withContext UsbTransferResult(false, message = "Android USB Host service unavailable.")
        if (!manager.hasPermission(device)) {
            return@withContext UsbTransferResult(false, message = "USB permission not granted for ${device.productName ?: device.deviceName}.")
        }
        val epSet = findPrinterInterfaces(device).firstOrNull { it.bulkOut != null }
            ?: return@withContext UsbTransferResult(false, message = "No USB Printer Bulk-OUT endpoint found on this device.")

        val conn = manager.openDevice(device)
            ?: return@withContext UsbTransferResult(false, message = "Failed to open USB device connection.")

        try {
            if (!conn.claimInterface(epSet.usbInterface, true)) {
                return@withContext UsbTransferResult(false, message = "Could not claim USB printer interface.")
            }
            val bulkOut = epSet.bulkOut!!
            val chunkSize = 16 * 1024
            var written = 0
            while (written < payload.size) {
                val len = minOf(chunkSize, payload.size - written)
                val slice = payload.copyOfRange(written, written + len)
                val res = conn.bulkTransfer(bulkOut, slice, len, 10_000)
                if (res < 0) {
                    return@withContext UsbTransferResult(
                        success = false,
                        bytesWritten = written,
                        message = "USB Bulk-OUT transfer interrupted at $written / ${payload.size} bytes."
                    )
                }
                written += res
                onProgress(written.toFloat() / payload.size.toFloat())
            }
            UsbTransferResult(
                success = true,
                bytesWritten = written,
                message = "Transferred $written bytes directly over USB OTG."
            )
        } finally {
            runCatching { conn.releaseInterface(epSet.usbInterface) }
            conn.close()
        }
    }

    /**
     * Sends an HTTP/1.1 request over an IPP-over-USB (`0x07/0x01/0x04`) interface.
     * Used natively by HP Smart Tank 589 USB printing & USB-eSCL scanning!
     */
    suspend fun sendHttpOverIppUsb(
        device: UsbDevice,
        method: String,
        path: String,
        contentType: String?,
        body: ByteArray,
        onProgress: (Float) -> Unit = {}
    ): UsbTransferResult = withContext(Dispatchers.IO) {
        val manager = usbManager
            ?: return@withContext UsbTransferResult(false, message = "USB Host service unavailable.")
        if (!manager.hasPermission(device)) {
            return@withContext UsbTransferResult(false, message = "USB permission required.")
        }
        val epSet = findPrinterInterfaces(device).firstOrNull { it.isIppUsb && it.bulkOut != null && it.bulkIn != null }
            ?: return@withContext UsbTransferResult(
                false,
                message = "Printer does not expose an IPP-over-USB (0x07/0x01/0x04) interface."
            )

        val conn = manager.openDevice(device)
            ?: return@withContext UsbTransferResult(false, message = "Unable to open USB device.")

        try {
            if (!conn.claimInterface(epSet.usbInterface, true)) {
                return@withContext UsbTransferResult(false, message = "Unable to claim IPP-USB interface.")
            }
            val header = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: localhost\r\n")
                if (!contentType.isNullOrBlank()) {
                    append("Content-Type: $contentType\r\n")
                }
                append("Content-Length: ${body.size}\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(StandardCharsets.US_ASCII)

            val fullReq = ByteArray(header.size + body.size)
            System.arraycopy(header, 0, fullReq, 0, header.size)
            System.arraycopy(body, 0, fullReq, header.size, body.size)

            var written = 0
            val chunk = 16 * 1024
            while (written < fullReq.size) {
                val len = minOf(chunk, fullReq.size - written)
                val slice = fullReq.copyOfRange(written, written + len)
                val res = conn.bulkTransfer(epSet.bulkOut, slice, len, 10_000)
                if (res < 0) {
                    return@withContext UsbTransferResult(
                        false,
                        bytesWritten = written,
                        message = "IPP-USB write failed at $written bytes."
                    )
                }
                written += res
                onProgress((written.toFloat() / fullReq.size.toFloat()) * 0.85f)
            }

            // Read HTTP response from Bulk-IN
            val respBaos = ByteArrayOutputStream()
            val readBuf = ByteArray(16 * 1024)
            var reads = 0
            while (reads < 256) {
                val n = conn.bulkTransfer(epSet.bulkIn, readBuf, readBuf.size, 4000)
                if (n <= 0) break
                respBaos.write(readBuf, 0, n)
                reads++
            }
            onProgress(1f)
            val rawResp = respBaos.toByteArray()
            if (rawResp.isEmpty()) {
                UsbTransferResult(false, written, message = "No HTTP response received from IPP-USB interface.")
            } else {
                UsbTransferResult(
                    success = true,
                    bytesWritten = written,
                    responseBytes = rawResp,
                    message = "IPP-USB exchange completed (${rawResp.size} response bytes)."
                )
            }
        } finally {
            runCatching { conn.releaseInterface(epSet.usbInterface) }
            conn.close()
        }
    }

    private fun findPrinterInterfaces(device: UsbDevice): List<UsbEndpointSet> {
        val list = mutableListOf<UsbEndpointSet>()
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_PRINTER) {
                var outEp: UsbEndpoint? = null
                var inEp: UsbEndpoint? = null
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                    }
                }
                list.add(
                    UsbEndpointSet(
                        usbInterface = iface,
                        bulkOut = outEp,
                        bulkIn = inEp,
                        isIppUsb = iface.interfaceProtocol == USB_PROTOCOL_IPP_USB
                    )
                )
            }
        }
        return list
    }

    private fun hasVendorScanInterface(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC &&
                (iface.interfaceSubclass == 4 || iface.interfaceSubclass == 1)
            ) {
                return true
            }
        }
        return false
    }

    private fun classifyUsbProtocol(
        vendorId: Int,
        model: String,
        cmdString: String,
        hasIppUsb: Boolean,
        hasBulkOut: Boolean
    ): Quad<PrinterProtocol, String, Boolean, String> {
        val cmdUpper = cmdString.uppercase()
        return when {
            hasIppUsb -> Quad(
                PrinterProtocol.IPP_USB,
                when (vendorId) {
                    VENDOR_HP -> "hp_smart_tank_589"
                    VENDOR_CANON -> "canon_driver"
                    VENDOR_BROTHER -> "brother_driver"
                    else -> "generic_ipp"
                },
                true,
                ""
            )
            hasBulkOut && (cmdUpper.contains("PCL") || vendorId == VENDOR_HP || vendorId == VENDOR_BROTHER) -> Quad(
                PrinterProtocol.PCL_RASTER,
                when {
                    vendorId == VENDOR_HP && model.contains("589", ignoreCase = true) -> "hp_smart_tank_589"
                    vendorId == VENDOR_BROTHER -> "brother_driver"
                    else -> "pcl_raster"
                },
                true,
                ""
            )
            hasBulkOut && (cmdUpper.contains("ESCPR") || vendorId == VENDOR_EPSON) -> Quad(
                PrinterProtocol.ESC_PR,
                "epson_escpr",
                true,
                ""
            )
            hasBulkOut && vendorId == VENDOR_CANON && (cmdUpper.contains("URF") || cmdUpper.contains("PDF") || cmdUpper.contains("PCL")) -> Quad(
                PrinterProtocol.PCL_RASTER,
                "canon_driver",
                true,
                ""
            )
            else -> Quad(
                PrinterProtocol.UNSUPPORTED,
                "unsupported",
                false,
                "Unsupported USB printer protocol (VID:${hex4(vendorId)}, CMD:'${cmdString.ifBlank { "none" }}'). " +
                    "Device does not expose IPP-over-USB, PCL, or ESC/P-R. Use Wi-Fi IPP if supported or install a model-specific driver module."
            )
        }
    }

    private fun isKnownPrinterVendor(vid: Int): Boolean =
        vid == VENDOR_HP || vid == VENDOR_EPSON || vid == VENDOR_CANON || vid == VENDOR_BROTHER

    private fun vendorLabel(vid: Int): String = when (vid) {
        VENDOR_HP -> "HP"
        VENDOR_EPSON -> "Epson"
        VENDOR_CANON -> "Canon"
        VENDOR_BROTHER -> "Brother"
        else -> "USB"
    }

    private fun extract1284Field(deviceId: String, key: String): String? {
        if (deviceId.isBlank()) return null
        val regex = Regex("(?:^|;)\\s*$key:([^;]+)", RegexOption.IGNORE_CASE)
        return regex.find(deviceId)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun hex4(v: Int): String = v.toString(16).uppercase().padStart(4, '0')

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
