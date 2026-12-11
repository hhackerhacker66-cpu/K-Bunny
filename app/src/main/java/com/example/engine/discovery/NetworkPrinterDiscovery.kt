package com.example.engine.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PrinterCapabilities
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.data.model.ScannerProtocol
import com.example.engine.ipp.IppClient
import com.example.engine.scanner.EsclScannerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Genuine mDNS/Bonjour (Android NsdManager) + TCP/IPP/eSCL Network Discovery Engine.
 * Discovers real printers and scanners on Wi-Fi / LAN / Wi-Fi Direct without third-party apps.
 * Never fabricates fake printers.
 */
class NetworkPrinterDiscovery(
    private val context: Context,
    private val ippClient: IppClient,
    private val esclEngine: EsclScannerEngine
) {
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private var probeJob: Job? = null

    private val _discoveredPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = _discoveredPrinters.asStateFlow()

    private val _discoveredScanners = MutableStateFlow<List<DiscoveredScanner>>(emptyList())
    val discoveredScanners: StateFlow<List<DiscoveredScanner>> = _discoveredScanners.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _diagnosticLog = MutableStateFlow<List<String>>(emptyList())
    val diagnosticLog: StateFlow<List<String>> = _diagnosticLog.asStateFlow()

    private fun log(msg: String) {
        _diagnosticLog.value = (_diagnosticLog.value + msg).takeLast(30)
    }

    fun startDiscovery() {
        stopDiscovery()
        _isSearching.value = true
        _discoveredPrinters.value = emptyList()
        _discoveredScanners.value = emptyList()
        log("Starting native mDNS discovery (_ipp, _ipps, _pdl-datastream, _uscan, _uscans)...")

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("GopiPrintNsdLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val serviceTypes = listOf(
            "_ipp._tcp.",
            "_ipps._tcp.",
            "_pdl-datastream._tcp.",
            "_uscan._tcp.",
            "_uscans._tcp."
        )

        val manager = nsdManager
        if (manager == null) {
            log("Android NsdManager unavailable on this device.")
            _isSearching.value = false
            return
        }

        serviceTypes.forEach { svcType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    log("Listening for $regType")
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    resolveDiscoveredService(manager, serviceInfo, svcType)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    log("Lost service: ${serviceInfo.serviceName}")
                }

                override fun onDiscoveryStopped(serviceType: String) {}

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    log("Discovery failed for $serviceType (code $errorCode)")
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            runCatching {
                manager.discoverServices(svcType, NsdManager.PROTOCOL_DNS_SD, listener)
                activeListeners.add(listener)
            }.onFailure {
                log("Could not start discovery for $svcType: ${it.message}")
            }
        }

        // Also probe HP Wi-Fi Direct gateway (192.168.223.1) quietly if reachable
        probeJob = scope.launch {
            probeWifiDirectGateway("192.168.223.1")
        }
    }

    fun stopDiscovery() {
        probeJob?.cancel()
        val manager = nsdManager
        activeListeners.forEach { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        activeListeners.clear()
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
        _isSearching.value = false
    }

    @Suppress("DEPRECATION")
    private fun resolveDiscoveredService(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        serviceType: String
    ) {
        runCatching {
            manager.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                        log("Resolve failed for ${si.serviceName} (err $errorCode)")
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val host = resolved.host?.hostAddress ?: return
                        val port = resolved.port
                        val name = resolved.serviceName.ifBlank { "Network Printer ($host)" }
                        val rp = resolved.attributes["rp"]?.let { String(it) }?.let {
                            if (it.startsWith("/")) it else "/$it"
                        } ?: "/ipp/print"
                        val ty = resolved.attributes["ty"]?.let { String(it) }.orEmpty()

                        log("Resolved $name at $host:$port ($serviceType)")

                        if (serviceType.contains("uscan")) {
                            val useTls = serviceType.contains("uscans")
                            val rs = resolved.attributes["rs"]?.let { String(it) } ?: "eSCL"
                            val scheme = if (useTls) "https" else "http"
                            val cleanRs = rs.trimStart('/')
                            val baseUrl = "$scheme://$host:$port/$cleanRs"
                            scope.launch {
                                val scanner = esclEngine.probeScanner(host, baseUrl, name)
                                if (scanner != null) {
                                    upsertScanner(scanner)
                                }
                            }
                        } else {
                            val useTls = serviceType.contains("ipps")
                            val isRaw = serviceType.contains("pdl-datastream")
                            scope.launch {
                                val printer = if (isRaw) {
                                    buildRawTcpPrinter(name, ty, host, port)
                                } else {
                                    probeIppEndpoint(name, host, port, rp, useTls, PrinterTransport.WIFI_IPP)
                                }
                                if (printer != null) {
                                    upsertPrinter(printer)
                                }
                            }
                        }
                    }
                }
            )
        }
    }

    /**
     * Tests and probes a manual IP address (or Wi-Fi Direct gateway like HP Smart Tank 589's 192.168.223.1).
     * Performs REAL network IPP, Raw TCP 9100, and eSCL capability handshakes.
     */
    suspend fun probeManualIpPrinter(
        host: String,
        port: Int = 631,
        resourcePath: String = "/ipp/print",
        customName: String = "",
        transport: PrinterTransport = PrinterTransport.WIFI_IPP
    ): Result<DiscoveredPrinter> = withContext(Dispatchers.IO) {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid printer IP address or hostname."))
        }
        log("Probing $trimmedHost:$port$resourcePath ...")

        // 1. Try IPP HTTP first
        val ippHttp = probeIppEndpoint(customName.ifBlank { "Printer ($trimmedHost)" }, trimmedHost, port, resourcePath, false, transport)
        if (ippHttp != null) {
            upsertPrinter(ippHttp)
            return@withContext Result.success(ippHttp)
        }

        // 2. Try IPPS (TLS)
        val ippHttps = probeIppEndpoint(customName.ifBlank { "Printer ($trimmedHost)" }, trimmedHost, if (port == 631) 631 else port, resourcePath, true, transport)
        if (ippHttps != null) {
            upsertPrinter(ippHttps)
            return@withContext Result.success(ippHttps)
        }

        // 3. Try Raw TCP 9100 (JetDirect / PCL / ESC-PR)
        val rawPort = if (port == 631) 9100 else port
        if (isTcpPortOpen(trimmedHost, rawPort, 2000)) {
            val rawPrinter = buildRawTcpPrinter(
                name = customName.ifBlank { "Network Raw Printer ($trimmedHost)" },
                model = "Raw TCP $rawPort (PCL/ESC)",
                host = trimmedHost,
                port = rawPort
            )
            upsertPrinter(rawPrinter)
            return@withContext Result.success(rawPrinter)
        }

        Result.failure(
            IllegalStateException(
                "Could not reach printer at $trimmedHost on IPP ($port) or Raw TCP (9100). " +
                    "Verify the printer is powered on and connected to the same Wi-Fi or Wi-Fi Direct network."
            )
        )
    }

    private suspend fun probeWifiDirectGateway(gatewayIp: String) {
        if (!isTcpPortOpen(gatewayIp, 631, 900)) return
        log("Wi-Fi Direct printer gateway detected at $gatewayIp")
        val printer = probeIppEndpoint(
            fallbackName = "Wi-Fi Direct Printer ($gatewayIp)",
            host = gatewayIp,
            port = 631,
            resourcePath = "/ipp/print",
            useTls = false,
            transport = PrinterTransport.WIFI_DIRECT
        )
        if (printer != null) {
            upsertPrinter(printer)
        }
    }

    private suspend fun probeIppEndpoint(
        fallbackName: String,
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        transport: PrinterTransport
    ): DiscoveredPrinter? {
        val capsResult = ippClient.probePrinterCapabilities(host, port, resourcePath, useTls)
        val caps = capsResult.getOrNull() ?: return null
        val model = caps.makeAndModel.ifBlank { fallbackName }
        val isHp589 = model.contains("Smart Tank 58", ignoreCase = true) ||
            model.contains("Smart Tank 5", ignoreCase = true) ||
            model.contains("589", ignoreCase = true)

        val chosenProtocol = when {
            caps.supportedFormats.any { it.equals("application/pdf", ignoreCase = true) } -> PrinterProtocol.IPP_PDF
            caps.supportedFormats.any { it.equals("image/pwg-raster", ignoreCase = true) } -> PrinterProtocol.IPP_PWG_RASTER
            caps.supportedFormats.any { it.equals("image/urf", ignoreCase = true) } -> PrinterProtocol.IPP_URF
            caps.supportedFormats.any { it.equals("application/PCLm", ignoreCase = true) } -> PrinterProtocol.IPP_PCLM
            caps.supportedFormats.any { it.equals("image/jpeg", ignoreCase = true) } -> PrinterProtocol.IPP_JPEG
            else -> PrinterProtocol.IPP_PWG_RASTER
        }

        // Also probe eSCL scanner on this printer host (HP Smart Tank 589 serves eSCL on :8080/eSCL and :443/eSCL)
        val esclScanner = esclEngine.discoverEsclOnHost(host, model)
        if (esclScanner != null) {
            upsertScanner(esclScanner)
        }

        val driverId = when {
            isHp589 -> "hp_smart_tank_589"
            model.contains("Canon", ignoreCase = true) || fallbackName.contains("Canon", ignoreCase = true) -> "canon_driver"
            model.contains("Brother", ignoreCase = true) || fallbackName.contains("Brother", ignoreCase = true) -> "brother_driver"
            model.contains("Epson", ignoreCase = true) || fallbackName.contains("Epson", ignoreCase = true) -> "epson_escpr"
            else -> "generic_ipp"
        }
        return DiscoveredPrinter(
            id = "ipp:$host:$port$resourcePath",
            name = fallbackName.ifBlank { model },
            model = model,
            transport = transport,
            protocol = chosenProtocol,
            hostAddress = host,
            port = port,
            resourcePath = resourcePath,
            useTls = useTls,
            isOnline = true,
            supportsScanning = esclScanner != null,
            scannerProtocol = esclScanner?.protocol ?: ScannerProtocol.UNSUPPORTED,
            scannerBaseUrl = esclScanner?.baseUrl.orEmpty(),
            driverId = driverId,
            capabilities = caps.copy(
                supportsEsclScan = esclScanner != null,
                detectedDriverId = driverId
            ),
            isCompatible = true
        )
    }

    private fun buildRawTcpPrinter(
        name: String,
        model: String,
        host: String,
        port: Int
    ): DiscoveredPrinter {
        val isEpson = name.contains("Epson", ignoreCase = true) || model.contains("Epson", ignoreCase = true)
        return DiscoveredPrinter(
            id = "raw:$host:$port",
            name = name,
            model = model.ifBlank { "Raw TCP/9100 Printer" },
            transport = PrinterTransport.RAW_TCP,
            protocol = if (isEpson) PrinterProtocol.ESC_PR else PrinterProtocol.PCL_RASTER,
            hostAddress = host,
            port = port,
            isOnline = true,
            driverId = if (isEpson) "epson_escpr" else "pcl_raster",
            capabilities = PrinterCapabilities(
                makeAndModel = model.ifBlank { name },
                printerState = "Port $port Open",
                compatibilityNote = if (isEpson) {
                    "Raw TCP $port (Epson ESC/P-R driver)"
                } else {
                    "Raw TCP $port (PCL Raster driver)"
                }
            ),
            isCompatible = true
        )
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    private fun upsertPrinter(printer: DiscoveredPrinter) {
        val current = _discoveredPrinters.value.toMutableList()
        val idx = current.indexOfFirst { it.id == printer.id || (it.hostAddress == printer.hostAddress && it.hostAddress.isNotBlank()) }
        if (idx >= 0) current[idx] = printer else current.add(printer)
        _discoveredPrinters.value = current
    }

    private fun upsertScanner(scanner: DiscoveredScanner) {
        val current = _discoveredScanners.value.toMutableList()
        val idx = current.indexOfFirst { it.id == scanner.id || it.hostAddress == scanner.hostAddress }
        if (idx >= 0) current[idx] = scanner else current.add(scanner)
        _discoveredScanners.value = current
    }
}
