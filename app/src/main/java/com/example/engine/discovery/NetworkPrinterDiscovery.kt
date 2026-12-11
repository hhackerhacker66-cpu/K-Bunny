package com.example.engine.discovery

import android.content.Context
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Multi-Layer Real Wi-Fi Printer & Scanner Discovery Engine.
 * Combines 4 independent native discovery mechanisms so nearby Wi-Fi & Wi-Fi Direct printers
 * are reliably discovered across all routers and Android 7–16 devices:
 *  1. Fixed Android NsdManager (API 34+ registerServiceInfoCallback, API < 34 Mutex-serialized resolveService, no trailing dot)
 *  2. Direct Raw RFC 6762/6763 mDNS Multicast UDP 224.0.0.251:5353 bound to active Wi-Fi interface
 *  3. Wi-Fi Router Gateway & Multi-Brand Wi-Fi Direct Gateway probing (HP, Canon, Epson, Brother, P2P)
 *  4. Fast bounded active /24 local Wi-Fi subnet sweep on IPP (631) & Raw TCP (9100) using Wi-Fi Network socket binding
 *
 * Strictly zero fake/simulated printers. Never silently fails on permission or Wi-Fi errors.
 */
class NetworkPrinterDiscovery(
    private val context: Context,
    private val ippClient: IppClient,
    private val esclEngine: EsclScannerEngine
) {
    companion object {
        private val NSD_SERVICE_TYPES = listOf(
            "_ipp._tcp",
            "_ipps._tcp",
            "_pdl-datastream._tcp",
            "_printer._tcp",
            "_uscan._tcp",
            "_uscans._tcp"
        )

        private val COMMON_IPP_PATHS = listOf(
            "/ipp/print",
            "/ipp/port1",
            "/ipp/printer",
            "/ipp",
            "/"
        )

        private val WIFI_DIRECT_GATEWAYS = listOf(
            "192.168.223.1",   // HP Smart Tank / DeskJet / LaserJet Wi-Fi Direct
            "192.168.11.1",    // Brother Wi-Fi Direct
            "192.168.192.168", // Epson Wi-Fi Direct
            "192.168.100.1",   // Canon Wi-Fi Direct
            "192.168.49.1"     // Android Wi-Fi P2P group owner
        )
    }

    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveMutex = Mutex()
    private val nsdExecutor = Executors.newCachedThreadPool()

    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val activeInfoCallbacks = mutableListOf<Any>()
    private var scanOrchestratorJob: Job? = null

    private val _discoveredPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = _discoveredPrinters.asStateFlow()

    private val _discoveredScanners = MutableStateFlow<List<DiscoveredScanner>>(emptyList())
    val discoveredScanners: StateFlow<List<DiscoveredScanner>> = _discoveredScanners.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    private val _discoveryError = MutableStateFlow<String?>(null)
    val discoveryError: StateFlow<String?> = _discoveryError.asStateFlow()

    private val _wifiSummary = MutableStateFlow("Checking Wi-Fi...")
    val wifiSummary: StateFlow<String> = _wifiSummary.asStateFlow()

    private val _diagnosticLog = MutableStateFlow<List<String>>(emptyList())
    val diagnosticLog: StateFlow<List<String>> = _diagnosticLog.asStateFlow()

    private fun log(msg: String) {
        _diagnosticLog.value = (_diagnosticLog.value + msg).takeLast(40)
    }

    fun startDiscovery(clearExisting: Boolean = false) {
        stopDiscovery()
        _discoveryError.value = null

        val wifiInfo = WifiPermissionHelper.inspectActiveWifiNetwork(context)
        if (!wifiInfo.isWifiConnected) {
            _wifiSummary.value = "Wi-Fi is OFF or not connected"
            _discoveryError.value = "Phone is not connected to Wi-Fi or a printer's Wi-Fi Direct hotspot. Connect to Wi-Fi and tap Rescan."
            log("Aborted scan: Wi-Fi is disconnected.")
            return
        }

        val hasPerm = WifiPermissionHelper.hasDiscoveryPermissions(context)
        if (!hasPerm) {
            _wifiSummary.value = "Wi-Fi IP: ${wifiInfo.localIpv4 ?: "Connected"} (Permission required)"
            _discoveryError.value = WifiPermissionHelper.permissionRationaleText()
            log("Discovery permission missing — prompting user.")
            // Still surface permission error explicitly; do not silently pretend everything is fine.
            return
        }

        _isSearching.value = true
        _scanProgress.value = 0.05f
        _wifiSummary.value = "Wi-Fi Connected • IP ${wifiInfo.localIpv4 ?: "Active"}" +
            (wifiInfo.subnetPrefix?.let { " ($it.x)" } ?: "")
        if (clearExisting) {
            _discoveredPrinters.value = emptyList()
            _discoveredScanners.value = emptyList()
        }

        log("Starting 4-layer Wi-Fi discovery on ${wifiInfo.localIpv4 ?: "WLAN"}...")

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("GopiPrintMdnsLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            log("MulticastLock note: ${it.message}")
        }

        // Layer 1: Fixed Android NsdManager (API 34+ registerServiceInfoCallback / API < 34 Mutex resolve)
        startNsdDiscovery()

        // Layers 2, 3, 4: Raw mDNS UDP 224.0.0.251 + Wi-Fi Direct Gateways + Active /24 Subnet Sweep
        scanOrchestratorJob = scope.launch {
            try {
                val mdnsJob = async {
                    val iface = WifiPermissionHelper.findWlanNetworkInterface(wifiInfo.interfaceName)
                    log("Layer 2: Raw mDNS query on ${iface?.name ?: "default"} (224.0.0.251:5353)")
                    val outcome = RawMdnsScanner.scanOnce(iface, listenDurationMs = 3000L) { rec ->
                        log("mDNS found: ${rec.serviceName} @ ${rec.hostAddress}:${rec.port} (${rec.serviceType})")
                        scope.launch { handleRawMdnsRecord(rec) }
                    }
                    if (outcome.permissionBlocked && outcome.errorMessage != null) {
                        _discoveryError.value = outcome.errorMessage
                        log(outcome.errorMessage)
                    } else if (outcome.errorMessage != null) {
                        log(outcome.errorMessage)
                    }
                }

                val gatewaysJob = async {
                    log("Layer 3: Probing router & Wi-Fi Direct printer gateways...")
                    val candidateGateways = buildSet {
                        wifiInfo.gatewayIpv4?.let { add(it) }
                        addAll(WIFI_DIRECT_GATEWAYS)
                    }
                    candidateGateways.map { gw ->
                        async { probeCandidateHost(gw, wifiInfo.wifiNetwork, isWifiDirectHint = gw in WIFI_DIRECT_GATEWAYS) }
                    }.awaitAll()
                }

                val subnetJob = async {
                    val prefix = wifiInfo.subnetPrefix
                    if (prefix != null) {
                        sweepLocalSubnet(prefix, wifiInfo.localIpv4, wifiInfo.wifiNetwork)
                    } else {
                        log("Layer 4 skipped: could not determine local IPv4 subnet.")
                    }
                }

                mdnsJob.await()
                _scanProgress.value = maxOf(_scanProgress.value, 0.45f)
                gatewaysJob.await()
                _scanProgress.value = maxOf(_scanProgress.value, 0.65f)
                subnetJob.await()
                _scanProgress.value = 1f

                // Give NsdManager a brief moment to settle any pending resolves
                delay(1200L)
                if (_discoveredPrinters.value.isEmpty() && _discoveryError.value == null) {
                    log("Scan complete: no Wi-Fi printers responded on ${wifiInfo.subnetPrefix ?: "local network"}.")
                } else {
                    log("Scan complete: ${_discoveredPrinters.value.size} Wi-Fi printer(s) detected.")
                }
            } finally {
                stopNsdListenersOnly()
                _isSearching.value = false
            }
        }
    }

    fun stopDiscovery() {
        scanOrchestratorJob?.cancel()
        scanOrchestratorJob = null
        stopNsdListenersOnly()
        _isSearching.value = false
    }

    private fun stopNsdListenersOnly() {
        val manager = nsdManager
        activeListeners.forEach { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        activeListeners.clear()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null) {
            activeInfoCallbacks.forEach { cb ->
                @Suppress("UNCHECKED_CAST")
                runCatching { manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }
            }
        }
        activeInfoCallbacks.clear()
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }

    private fun startNsdDiscovery() {
        val manager = nsdManager
        if (manager == null) {
            log("Layer 1: Android NsdManager unavailable; relying on Raw mDNS + Subnet sweep.")
            return
        }

        NSD_SERVICE_TYPES.forEach { svcType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    log("NSD listening: $regType")
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    scope.launch {
                        resolveNsdServiceSafely(manager, serviceInfo, svcType)
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    log("NSD service lost: ${serviceInfo.serviceName}")
                }

                override fun onDiscoveryStopped(serviceType: String) {}

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    log("NSD start failed for $serviceType (code $errorCode)")
                    runCatching { manager.stopServiceDiscovery(this) }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

            runCatching {
                manager.discoverServices(svcType, NsdManager.PROTOCOL_DNS_SD, listener)
                activeListeners.add(listener)
            }.onFailure { err ->
                log("NSD discoverServices($svcType) error: ${err.message}")
            }
        }
    }

    private suspend fun resolveNsdServiceSafely(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        serviceType: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14/15/16 non-deprecated concurrent API
            val callback = object : NsdManager.ServiceInfoCallback {
                private var handled = false
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    log("NSD callback reg failed for ${serviceInfo.serviceName} (code $errorCode)")
                }

                override fun onServiceUpdated(resolved: NsdServiceInfo) {
                    if (handled) return
                    val ipv4 = resolved.hostAddresses
                        .filterIsInstance<Inet4Address>()
                        .firstOrNull { !it.isLoopbackAddress }
                        ?.hostAddress
                        ?: resolved.hostAddresses.firstOrNull()?.hostAddress
                        ?: return
                    handled = true
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                    activeInfoCallbacks.remove(this)
                    scope.launch {
                        handleResolvedService(
                            name = resolved.serviceName,
                            host = ipv4,
                            port = resolved.port,
                            serviceType = serviceType,
                            txtAttrs = resolved.attributes.mapValues { (_, v) -> v?.let { String(it) }.orEmpty() }
                        )
                    }
                }

                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            }
            runCatching {
                activeInfoCallbacks.add(callback)
                manager.registerServiceInfoCallback(serviceInfo, nsdExecutor, callback)
            }.onFailure {
                log("NSD registerServiceInfoCallback failed: ${it.message}")
            }
        } else {
            // Android 7–13: MUST serialize resolveService() with Mutex to avoid FAILURE_ALREADY_ACTIVE (3)
            resolveMutex.withLock {
                val resolved = suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                    @Suppress("DEPRECATION")
                    runCatching {
                        manager.resolveService(
                            serviceInfo,
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                                    log("NSD resolve failed for ${si.serviceName} (err $errorCode)")
                                    if (cont.isActive) cont.resume(null)
                                }

                                override fun onServiceResolved(info: NsdServiceInfo) {
                                    if (cont.isActive) cont.resume(info)
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                if (resolved != null) {
                    @Suppress("DEPRECATION")
                    val host = resolved.host?.hostAddress ?: return@withLock
                    handleResolvedService(
                        name = resolved.serviceName,
                        host = host,
                        port = resolved.port,
                        serviceType = serviceType,
                        txtAttrs = resolved.attributes.mapValues { (_, v) -> v?.let { String(it) }.orEmpty() }
                    )
                }
            }
        }
    }

    private suspend fun handleRawMdnsRecord(rec: MdnsDiscoveredRecord) {
        handleResolvedService(
            name = rec.serviceName,
            host = rec.hostAddress,
            port = rec.port,
            serviceType = rec.serviceType,
            txtAttrs = rec.txtRecords
        )
    }

    private suspend fun handleResolvedService(
        name: String,
        host: String,
        port: Int,
        serviceType: String,
        txtAttrs: Map<String, String>
    ) {
        val cleanName = name.ifBlank { "Wi-Fi Printer ($host)" }
        val rp = txtAttrs["rp"]?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("/")) it else "/$it"
        } ?: "/ipp/print"
        val ty = txtAttrs["ty"].orEmpty()

        log("Resolved $cleanName at $host:$port ($serviceType)")

        if (serviceType.contains("uscan", ignoreCase = true)) {
            val useTls = serviceType.contains("uscans", ignoreCase = true)
            val rs = txtAttrs["rs"]?.ifBlank { "eSCL" } ?: "eSCL"
            val scheme = if (useTls) "https" else "http"
            val baseUrl = "$scheme://$host:$port/${rs.trimStart('/')}"
            val scanner = esclEngine.probeScanner(host, baseUrl, cleanName)
            if (scanner != null) upsertScanner(scanner)
            return
        }

        if (serviceType.contains("pdl-datastream", ignoreCase = true)) {
            val rawPrinter = buildRawTcpPrinter(cleanName, ty, host, port)
            upsertPrinter(rawPrinter)
            // Also check if this printer supports IPP on 631 for richer printing
            probeIppMultiPath(cleanName, host, 631, listOf("/ipp/print", "/ipp/port1"), false, PrinterTransport.WIFI_IPP)
                ?.let { upsertPrinter(it) }
            return
        }

        val useTls = serviceType.contains("ipps", ignoreCase = true)
        val transport = if (host in WIFI_DIRECT_GATEWAYS) PrinterTransport.WIFI_DIRECT else PrinterTransport.WIFI_IPP
        val candidatePaths = listOf(rp) + COMMON_IPP_PATHS.filterNot { it == rp }
        val ippPrinter = probeIppMultiPath(cleanName, host, port, candidatePaths, useTls, transport)
            ?: probeIppMultiPath(cleanName, host, 631, candidatePaths, !useTls, transport)

        if (ippPrinter != null) {
            upsertPrinter(ippPrinter)
        } else if (isTcpPortOpen(host, 9100, 900, WifiPermissionHelper.inspectActiveWifiNetwork(context).wifiNetwork)) {
            upsertPrinter(buildRawTcpPrinter(cleanName, ty, host, 9100))
        }
    }

    /**
     * Layer 4: Bounded concurrent /24 subnet sweep using the active Wi-Fi Network SocketFactory.
     * Finds Wi-Fi printers on routers that block mDNS multicast!
     */
    private suspend fun sweepLocalSubnet(
        subnetPrefix: String,
        localIp: String?,
        wifiNetwork: Network?
    ) = coroutineScope {
        log("Layer 4: Sweeping Wi-Fi subnet $subnetPrefix.1–254 for IPP (631) & Raw (9100)...")
        val semaphore = Semaphore(48)
        val completed = AtomicInteger(0)
        val targets = (1..254).map { "$subnetPrefix.$it" }.filterNot { it == localIp }

        targets.map { ip ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    probeCandidateHost(ip, wifiNetwork, isWifiDirectHint = false, fastTimeoutMs = 260)
                }
                val done = completed.incrementAndGet()
                if (done % 16 == 0 || done == targets.size) {
                    _scanProgress.value = (0.15f + (done.toFloat() / targets.size.toFloat()) * 0.8f).coerceAtMost(0.95f)
                }
            }
        }.awaitAll()
    }

    private suspend fun probeCandidateHost(
        host: String,
        wifiNetwork: Network?,
        isWifiDirectHint: Boolean,
        fastTimeoutMs: Int = 550
    ) {
        val port631Open = isTcpPortOpen(host, 631, fastTimeoutMs, wifiNetwork)
        val transport = if (isWifiDirectHint) PrinterTransport.WIFI_DIRECT else PrinterTransport.WIFI_IPP
        if (port631Open) {
            val found = probeIppMultiPath(
                fallbackName = if (isWifiDirectHint) "Wi-Fi Direct Printer ($host)" else "Wi-Fi Printer ($host)",
                host = host,
                port = 631,
                paths = COMMON_IPP_PATHS,
                useTls = false,
                transport = transport
            ) ?: probeIppMultiPath(
                fallbackName = if (isWifiDirectHint) "Wi-Fi Direct Printer ($host)" else "Wi-Fi Printer ($host)",
                host = host,
                port = 631,
                paths = COMMON_IPP_PATHS,
                useTls = true,
                transport = transport
            )
            if (found != null) {
                log("Subnet/Gateway found IPP printer: ${found.model} @ $host")
                upsertPrinter(found)
                return
            }
        }

        if (isTcpPortOpen(host, 9100, fastTimeoutMs, wifiNetwork)) {
            log("Subnet/Gateway found Raw TCP 9100 printer @ $host")
            upsertPrinter(
                buildRawTcpPrinter(
                    name = if (isWifiDirectHint) "Wi-Fi Direct Printer ($host)" else "Network Printer ($host)",
                    model = "Network Raw TCP/9100 Printer",
                    host = host,
                    port = 9100
                )
            )
        }
    }

    /**
     * Manual IP connection & availability check.
     * Automatically detects IPP (HTTP), IPPS (HTTPS/TLS), multiple brand IPP paths, and Raw TCP 9100.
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
            return@withContext Result.failure(IllegalArgumentException("Enter a valid printer IP address (e.g. 192.168.1.45)."))
        }

        val wifiInfo = WifiPermissionHelper.inspectActiveWifiNetwork(context)
        if (!wifiInfo.isWifiConnected) {
            return@withContext Result.failure(
                IllegalStateException("Phone is not connected to Wi-Fi. Connect to the same Wi-Fi router or printer Wi-Fi Direct hotspot first.")
            )
        }

        log("Manual probe: $trimmedHost (auto-detecting IPP/IPPS/9100)...")
        val candidatePaths = buildList {
            if (resourcePath.isNotBlank()) add(if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath")
            COMMON_IPP_PATHS.forEach { if (it !in this) add(it) }
        }
        val fallbackName = customName.ifBlank { "Wi-Fi Printer ($trimmedHost)" }

        // 1. Try IPP HTTP on requested port (default 631)
        val ippHttp = probeIppMultiPath(fallbackName, trimmedHost, port, candidatePaths, false, transport)
        if (ippHttp != null) {
            upsertPrinter(ippHttp)
            return@withContext Result.success(ippHttp)
        }

        // 2. Try IPPS (TLS) on requested port or 443
        val ippHttps = probeIppMultiPath(fallbackName, trimmedHost, port, candidatePaths, true, transport)
            ?: if (port != 443) probeIppMultiPath(fallbackName, trimmedHost, 443, candidatePaths, true, transport) else null
        if (ippHttps != null) {
            upsertPrinter(ippHttps)
            return@withContext Result.success(ippHttps)
        }

        // 3. Try Raw TCP 9100 (JetDirect / PCL / ESC-PR)
        val rawPort = if (port == 631) 9100 else port
        if (isTcpPortOpen(trimmedHost, rawPort, 2000, wifiInfo.wifiNetwork)) {
            val rawPrinter = buildRawTcpPrinter(
                name = customName.ifBlank { "Network Printer ($trimmedHost)" },
                model = "Raw TCP $rawPort (PCL/ESC)",
                host = trimmedHost,
                port = rawPort
            )
            upsertPrinter(rawPrinter)
            return@withContext Result.success(rawPrinter)
        }

        Result.failure(
            IllegalStateException(
                "Printer at $trimmedHost did not respond on IPP ($port), IPPS, or Raw TCP (9100). " +
                    "Check that the printer is powered ON, connected to the same Wi-Fi network, and its IP is correct."
            )
        )
    }

    fun markPrinterDisconnected(printerId: String) {
        _discoveredPrinters.value = _discoveredPrinters.value.map { p ->
            if (p.id == printerId) p.copy(isOnline = false) else p
        }
    }

    private suspend fun probeIppMultiPath(
        fallbackName: String,
        host: String,
        port: Int,
        paths: List<String>,
        useTls: Boolean,
        transport: PrinterTransport
    ): DiscoveredPrinter? {
        for (path in paths) {
            val found = probeIppEndpoint(fallbackName, host, port, path, useTls, transport)
            if (found != null) return found
        }
        return null
    }

    private suspend fun probeIppEndpoint(
        fallbackName: String,
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        transport: PrinterTransport
    ): DiscoveredPrinter? {
        val capsResult = ippClient.probePrinterCapabilities(host, port, resourcePath, useTls, timeoutSeconds = 4L)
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

        val esclScanner = runCatching { esclEngine.discoverEsclOnHost(host, model) }.getOrNull()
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

        val displayName = if (fallbackName.startsWith("Wi-Fi Printer (") && caps.makeAndModel.isNotBlank()) {
            caps.makeAndModel
        } else {
            fallbackName.ifBlank { model }
        }

        return DiscoveredPrinter(
            id = "ipp:$host:$port$resourcePath",
            name = displayName,
            model = model,
            transport = transport,
            protocol = chosenProtocol,
            hostAddress = host,
            port = port,
            resourcePath = resourcePath,
            useTls = useTls,
            isOnline = true,
            lastConnectedAt = System.currentTimeMillis(),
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
            lastConnectedAt = System.currentTimeMillis(),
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

    private fun isTcpPortOpen(
        host: String,
        port: Int,
        timeoutMs: Int,
        wifiNetwork: Network?
    ): Boolean {
        return runCatching {
            val socket = if (wifiNetwork != null) {
                wifiNetwork.socketFactory.createSocket()
            } else {
                Socket()
            }
            socket.use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    private fun upsertPrinter(printer: DiscoveredPrinter) {
        val current = _discoveredPrinters.value.toMutableList()
        val idx = current.indexOfFirst {
            it.id == printer.id || (it.hostAddress == printer.hostAddress && it.hostAddress.isNotBlank())
        }
        if (idx >= 0) {
            // Prefer IPP/IPPS over Raw TCP when the same IP exposes both
            val existing = current[idx]
            if (existing.transport == PrinterTransport.WIFI_IPP && printer.transport == PrinterTransport.RAW_TCP) {
                return
            }
            current[idx] = printer
        } else {
            current.add(printer)
        }
        _discoveredPrinters.value = current
    }

    private fun upsertScanner(scanner: DiscoveredScanner) {
        val current = _discoveredScanners.value.toMutableList()
        val idx = current.indexOfFirst { it.id == scanner.id || it.hostAddress == scanner.hostAddress }
        if (idx >= 0) current[idx] = scanner else current.add(scanner)
        _discoveredScanners.value = current
    }
}
