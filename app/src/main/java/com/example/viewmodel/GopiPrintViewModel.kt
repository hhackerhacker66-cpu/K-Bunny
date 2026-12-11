package com.example.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.PrintJobEntity
import com.example.data.local.PrintPresetEntity
import com.example.data.local.SavedPrinterEntity
import com.example.data.local.SavedProjectEntity
import com.example.data.local.StorageStats
import com.example.data.model.ActivePrintJob
import com.example.data.model.AppPreferences
import com.example.data.model.ConnectionStatus
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PaperSize
import com.example.data.model.PrintQuality
import com.example.data.model.PrintSettings
import com.example.data.model.PrinterCapabilities
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.data.model.ProjectType
import com.example.data.model.ScanJobSettings
import com.example.data.repository.GopiPrintRepository
import com.example.data.repository.toDiscoveredPrinter
import com.example.engine.discovery.NetworkPrinterDiscovery
import com.example.engine.drivers.PrinterDriver
import com.example.engine.drivers.PrinterDriverRegistry
import com.example.engine.ipp.IppClient
import com.example.engine.queue.DirectPrintEngine
import com.example.engine.scanner.EsclScannerEngine
import com.example.engine.usb.UsbPrinterManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class PendingPrintPayload(
    val file: File,
    val mimeType: String,
    val documentName: String,
    val initialSettings: PrintSettings = PrintSettings()
)

class GopiPrintViewModel(application: Application) : AndroidViewModel(application) {

    val repository = GopiPrintRepository(application)
    val ippClient = IppClient(application)
    val usbPrinterManager = UsbPrinterManager(application)
    val esclScannerEngine = EsclScannerEngine(repository.storage, usbPrinterManager)
    val networkDiscovery = NetworkPrinterDiscovery(application, ippClient, esclScannerEngine)
    val driverRegistry = PrinterDriverRegistry(ippClient, usbPrinterManager)
    val printEngine = DirectPrintEngine(application, repository, driverRegistry, ippClient)

    val preferences: StateFlow<AppPreferences> = repository.preferencesFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppPreferences()
    )

    val savedPrinters: StateFlow<List<SavedPrinterEntity>> = repository.savedPrintersFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val printHistory: StateFlow<List<PrintJobEntity>> = repository.printHistoryFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val savedProjects: StateFlow<List<SavedProjectEntity>> = repository.savedProjectsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val savedPresets: StateFlow<List<PrintPresetEntity>> = repository.savedPresetsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val activeQueue: StateFlow<List<ActivePrintJob>> = printEngine.activeQueue

    private val _usbPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val usbPrinters: StateFlow<List<DiscoveredPrinter>> = _usbPrinters.asStateFlow()

    private val _usbScanners = MutableStateFlow<List<DiscoveredScanner>>(emptyList())
    val usbScanners: StateFlow<List<DiscoveredScanner>> = _usbScanners.asStateFlow()

    val networkPrinters: StateFlow<List<DiscoveredPrinter>> = networkDiscovery.discoveredPrinters
    val networkScanners: StateFlow<List<DiscoveredScanner>> = networkDiscovery.discoveredScanners
    val isSearchingPrinters: StateFlow<Boolean> = networkDiscovery.isSearching
    val wifiScanProgress: StateFlow<Float> = networkDiscovery.scanProgress
    val wifiDiscoveryError: StateFlow<String?> = networkDiscovery.discoveryError
    val wifiSummary: StateFlow<String> = networkDiscovery.wifiSummary
    val discoveryLogs: StateFlow<List<String>> = networkDiscovery.diagnosticLog

    private val _selectedPrinter = MutableStateFlow<DiscoveredPrinter?>(null)
    val selectedPrinter: StateFlow<DiscoveredPrinter?> = _selectedPrinter.asStateFlow()

    private val _pendingPrint = MutableStateFlow<PendingPrintPayload?>(null)
    val pendingPrint: StateFlow<PendingPrintPayload?> = _pendingPrint.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats(0L, 0L, 0L, 0))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _printerScanBusy = MutableStateFlow(false)
    val printerScanBusy: StateFlow<Boolean> = _printerScanBusy.asStateFlow()

    private val _printerScanStatus = MutableStateFlow("")
    val printerScanStatus: StateFlow<String> = _printerScanStatus.asStateFlow()

    private val _lastPrinterScannedFile = MutableStateFlow<File?>(null)
    val lastPrinterScannedFile: StateFlow<File?> = _lastPrinterScannedFile.asStateFlow()

    // 0 = Wi-Fi Printing Dashboard, 1 = USB OTG Printing Dashboard
    private val _printerDashboardTab = MutableStateFlow(0)
    val printerDashboardTab: StateFlow<Int> = _printerDashboardTab.asStateFlow()

    fun setPrinterDashboardTab(tab: Int) {
        _printerDashboardTab.value = tab.coerceIn(0, 1)
    }

    // Built-in Android Print Framework target (always available natively inside GOPI PRINT)
    val androidFrameworkPrinter = DiscoveredPrinter(
        id = "android_print_framework_local",
        name = "Android Native Print Spooler",
        model = "Built-in Android Print Framework / Save PDF",
        transport = PrinterTransport.ANDROID_PRINT,
        protocol = PrinterProtocol.ANDROID_FRAMEWORK,
        isOnline = true,
        driverId = "android_print_framework",
        capabilities = PrinterCapabilities(
            makeAndModel = "Android Print Framework",
            printerState = "Ready",
            compatibilityNote = "Hosted directly inside EASY PRINT via PrintDocumentAdapter"
        ),
        isCompatible = true
    )

    val allAvailablePrinters: StateFlow<List<DiscoveredPrinter>> = combine(
        usbPrinters,
        networkPrinters,
        savedPrinters
    ) { usb, net, saved ->
        val map = linkedMapOf<String, DiscoveredPrinter>()
        usb.forEach { map[it.id] = it }
        net.forEach { map[it.id] = it }
        saved.forEach { entity ->
            if (!map.containsKey(entity.id)) {
                map[entity.id] = entity.toDiscoveredPrinter()
            }
        }
        map.values.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allAvailableScanners: StateFlow<List<DiscoveredScanner>> = combine(
        usbScanners,
        networkScanners
    ) { usb, net ->
        (usb + net).distinctBy { it.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connectionStatus: StateFlow<ConnectionStatus> = combine(
        isSearchingPrinters,
        selectedPrinter,
        usbPrinters,
        networkPrinters
    ) { searching, selected, usb, net ->
        when {
            searching -> ConnectionStatus.SEARCHING
            selected?.isOnline == true -> ConnectionStatus.CONNECTED
            usb.any { it.isOnline } || net.any { it.isOnline } -> ConnectionStatus.CONNECTED
            else -> ConnectionStatus.DISCONNECTED
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConnectionStatus.DISCONNECTED)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED ||
                intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED
            ) {
                refreshUsbDevices()
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            application.registerReceiver(usbReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            application.registerReceiver(usbReceiver, filter)
        }
        refreshUsbDevices()
        refreshStorageStats()
        viewModelScope.launch {
            combine(savedPrinters, repository.preferencesFlow) { list, prefs -> list to prefs.lastUsedPrinterId }
                .collect { (list, lastId) ->
                    if (_selectedPrinter.value == null && list.isNotEmpty()) {
                        val remembered = if (lastId.isNotBlank()) list.firstOrNull { it.id == lastId } else null
                        val def = remembered ?: list.firstOrNull { it.isDefault } ?: list.first()
                        _selectedPrinter.value = def.toDiscoveredPrinter()
                    }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        networkDiscovery.stopDiscovery()
        runCatching { getApplication<Application>().unregisterReceiver(usbReceiver) }
    }

    fun installedDrivers(): List<PrinterDriver> = driverRegistry.getAllDrivers()

    fun showBanner(msg: String) {
        _statusBanner.value = msg
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun refreshUsbDevices() {
        _usbPrinters.value = usbPrinterManager.scanAttachedUsbPrinters()
        _usbScanners.value = usbPrinterManager.scanAttachedUsbScanners()
        val firstOnline = _usbPrinters.value.firstOrNull { it.isCompatible }
        if (_selectedPrinter.value == null && firstOnline != null) {
            _selectedPrinter.value = firstOnline
        }
    }

    fun startPrinterAndScannerSearch(clearExisting: Boolean = false) {
        refreshUsbDevices()
        networkDiscovery.startDiscovery(clearExisting = clearExisting)
    }

    fun stopPrinterSearch() {
        networkDiscovery.stopDiscovery()
    }

    fun connectOrReconnectWifiPrinter(
        printer: DiscoveredPrinter,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val probe = networkDiscovery.probeManualIpPrinter(
                host = printer.hostAddress,
                port = printer.port,
                resourcePath = printer.resourcePath,
                customName = printer.name,
                transport = printer.transport
            )
            probe.onSuccess { updated ->
                repository.savePrinter(
                    printer = updated,
                    setAsDefault = true,
                    defaultPaper = preferences.value.defaultPaperSize,
                    defaultQuality = preferences.value.defaultPrintQuality
                )
                _selectedPrinter.value = updated
                repository.settingsStore.updatePreferences { it.copy(lastUsedPrinterId = updated.id) }
                onResult(true, "Connected to ${updated.name} (${updated.hostAddress}) via ${updated.protocol.label}")
            }.onFailure { err ->
                networkDiscovery.markPrinterDisconnected(printer.id)
                if (_selectedPrinter.value?.id == printer.id) {
                    _selectedPrinter.value = printer.copy(isOnline = false)
                }
                onResult(false, err.message ?: "Printer unreachable at ${printer.hostAddress}")
            }
        }
    }

    fun disconnectWifiPrinter(printer: DiscoveredPrinter) {
        networkDiscovery.markPrinterDisconnected(printer.id)
        if (_selectedPrinter.value?.id == printer.id) {
            _selectedPrinter.value = printer.copy(isOnline = false)
        }
        showBanner("Disconnected from ${printer.name}")
    }

    fun selectPrinter(printer: DiscoveredPrinter) {
        _selectedPrinter.value = printer
        viewModelScope.launch {
            repository.settingsStore.updatePreferences { it.copy(lastUsedPrinterId = printer.id) }
        }
    }

    fun savePrintPreset(name: String, settings: PrintSettings) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.savePreset(
                com.example.data.local.PrintPresetEntity(
                    name = name.trim(),
                    paperSize = settings.paperSize.name,
                    orientation = settings.orientation.name,
                    colorMode = settings.colorMode.name,
                    quality = settings.quality.name,
                    margins = settings.margins.name,
                    borderless = settings.borderless,
                    duplexMode = settings.duplexMode.name,
                    scaleMode = settings.scaleMode.name,
                    photosPerSheet = settings.photosPerSheet,
                    copies = settings.copies
                )
            )
            showBanner("Saved print preset '$name'")
        }
    }

    fun deletePrintPreset(id: Long) {
        viewModelScope.launch { repository.deletePreset(id) }
    }

    suspend fun findDuplicatePrint(file: File, settings: PrintSettings): PrintJobEntity? {
        if (!preferences.value.duplicatePrintDetection) return null
        val hash = printEngine.computeContentFingerprint(file, settings)
        return repository.findRecentDuplicateJob(hash)
    }

    fun saveAndSelectPrinter(printer: DiscoveredPrinter, setAsDefault: Boolean = true) {
        viewModelScope.launch {
            repository.savePrinter(
                printer = printer,
                setAsDefault = setAsDefault,
                defaultPaper = preferences.value.defaultPaperSize,
                defaultQuality = preferences.value.defaultPrintQuality
            )
            _selectedPrinter.value = printer
            showBanner("Saved ${printer.name} (${printer.protocol.label})")
        }
    }

    fun setDefaultPrinter(printerId: String) {
        viewModelScope.launch {
            repository.setDefaultPrinter(printerId)
            allAvailablePrinters.value.firstOrNull { it.id == printerId }?.let {
                _selectedPrinter.value = it
            }
            showBanner("Default printer updated.")
        }
    }

    fun removeSavedPrinter(printerId: String) {
        viewModelScope.launch {
            repository.removePrinter(printerId)
            if (_selectedPrinter.value?.id == printerId) {
                _selectedPrinter.value = null
            }
            showBanner("Printer removed from saved devices.")
        }
    }

    fun addManualIpPrinter(
        host: String,
        port: Int,
        resourcePath: String,
        customName: String,
        transport: PrinterTransport = PrinterTransport.WIFI_IPP,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val result = networkDiscovery.probeManualIpPrinter(host, port, resourcePath, customName, transport)
            result.onSuccess { printer ->
                repository.savePrinter(printer, setAsDefault = true)
                _selectedPrinter.value = printer
                onResult(true, "Connected to ${printer.model} via ${printer.protocol.label}")
            }.onFailure { err ->
                onResult(false, err.message ?: "Unable to connect to $host")
            }
        }
    }

    fun testPrinterConnection(printer: DiscoveredPrinter, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            when (printer.transport) {
                PrinterTransport.USB_OTG -> {
                    val dev = usbPrinterManager.findUsbDeviceByName(printer.usbDeviceName)
                    if (dev == null) {
                        onResult(false, "USB printer is not attached. Check OTG cable and power.")
                    } else {
                        val perm = if (usbPrinterManager.hasPermission(dev)) true else usbPrinterManager.requestUsbPermission(dev)
                        if (!perm) {
                            onResult(false, "USB permission denied by Android.")
                        } else {
                            val id1284 = usbPrinterManager.readIeee1284DeviceId(dev)
                            refreshUsbDevices()
                            onResult(
                                printer.isCompatible,
                                if (printer.isCompatible) {
                                    "USB OK! ${if (id1284.isNotBlank()) "IEEE-1284: $id1284" else printer.capabilities.compatibilityNote}"
                                } else {
                                    printer.incompatibilityReason
                                }
                            )
                        }
                    }
                }
                PrinterTransport.ANDROID_PRINT -> {
                    onResult(true, "Android Native Print Framework is ready on this device.")
                }
                else -> {
                    val probe = networkDiscovery.probeManualIpPrinter(
                        host = printer.hostAddress,
                        port = printer.port,
                        resourcePath = printer.resourcePath,
                        customName = printer.name,
                        transport = printer.transport
                    )
                    probe.onSuccess { updated ->
                        repository.savePrinter(updated, setAsDefault = false)
                        _selectedPrinter.value = updated
                        val warnings = buildList {
                            if (updated.capabilities.lowPaperWarning) add("LOW PAPER")
                            if (updated.capabilities.lowInkWarning) add("LOW INK")
                        }
                        onResult(
                            true,
                            "Online • ${updated.capabilities.printerState} • ${updated.protocol.label}" +
                                (if (updated.supportsScanning) " • eSCL Scanner Ready" else "") +
                                (if (warnings.isNotEmpty()) " • Alerts: ${warnings.joinToString()}" else "")
                        )
                    }.onFailure { err ->
                        onResult(false, err.message ?: "Printer unreachable at ${printer.hostAddress}")
                    }
                }
            }
        }
    }

    fun openPrintPreview(
        file: File,
        mimeType: String,
        documentName: String,
        customSettings: PrintSettings? = null
    ) {
        val prefs = preferences.value
        val detectedPaper = selectedPrinter.value?.capabilities?.detectedPaperSize()
        _pendingPrint.value = PendingPrintPayload(
            file = file,
            mimeType = mimeType,
            documentName = documentName,
            initialSettings = customSettings ?: PrintSettings(
                paperSize = detectedPaper ?: prefs.defaultPaperSize,
                quality = prefs.defaultPrintQuality
            )
        )
    }

    fun startDirectPrint(
        payload: PendingPrintPayload,
        printer: DiscoveredPrinter,
        settings: PrintSettings,
        scheduleDelayMinutes: Int = 0,
        onFinished: (Boolean, String) -> Unit
    ) {
        printEngine.submitPrintJob(
            sourceFile = payload.file,
            mimeType = payload.mimeType,
            documentName = payload.documentName,
            printer = printer,
            settings = settings,
            scheduleDelayMinutes = scheduleDelayMinutes
        ) { ok, msg ->
            showBanner(msg)
            onFinished(ok, msg)
        }
    }

    fun retryHistoryJob(job: PrintJobEntity, onOpenedPreview: () -> Unit) {
        val file = File(job.sourceFilePath)
        if (!file.exists()) {
            showBanner("Original file is no longer in local storage.")
            return
        }
        openPrintPreview(file, job.mimeType, job.documentName)
        onOpenedPreview()
    }

    fun startHardwareScannerJob(scanner: DiscoveredScanner, settings: ScanJobSettings) {
        viewModelScope.launch {
            _printerScanBusy.value = true
            _printerScanStatus.value = "Connecting to ${scanner.name}..."
            val res = esclScannerEngine.executeScan(scanner, settings) { status ->
                _printerScanStatus.value = status
            }
            _printerScanBusy.value = false
            _printerScanStatus.value = res.message
            if (res.success && res.scannedFile != null) {
                _lastPrinterScannedFile.value = res.scannedFile
                repository.saveProject(
                    title = "Scan ${res.scannedFile.nameWithoutExtension}",
                    type = ProjectType.PRINTER_SCAN,
                    file = res.scannedFile,
                    mimeType = res.mimeType,
                    metadataSummary = "${settings.resolutionDpi} DPI • ${settings.colorMode.label} • ${scanner.name}"
                )
                refreshStorageStats()
            }
        }
    }

    fun probeManualScannerIp(host: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val found = esclScannerEngine.discoverEsclOnHost(host.trim(), "eSCL Scanner ($host)")
            if (found != null) {
                networkDiscovery.probeManualIpPrinter(host.trim())
                onResult(true, "Found compatible eSCL/AirScan scanner at ${found.baseUrl}")
            } else {
                onResult(
                    false,
                    "No eSCL/AirScan scanner endpoint found on $host (:8080, :443, :80). " +
                        "Verify Web Services / AirScan is enabled in the printer's network settings."
                )
            }
        }
    }

    fun saveStudioProject(
        title: String,
        type: ProjectType,
        file: File,
        mimeType: String,
        pageCount: Int = 1,
        summary: String = ""
    ) {
        viewModelScope.launch {
            repository.saveProject(title, type, file, mimeType, pageCount, summary)
            refreshStorageStats()
            showBanner("Saved '$title' to local projects.")
        }
    }

    fun deleteProject(project: SavedProjectEntity) {
        viewModelScope.launch {
            repository.deleteProject(project)
            refreshStorageStats()
        }
    }

    fun deleteHistoryJob(id: Long) {
        viewModelScope.launch { repository.deletePrintJob(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch { repository.clearPrintHistory() }
    }

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            repository.settingsStore.updatePreferences(transform)
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _storageStats.value = repository.storage.computeStorageStats()
        }
    }

    fun clearTemporaryCache() {
        viewModelScope.launch {
            val freed = repository.storage.clearTemporaryCache()
            refreshStorageStats()
            showBanner("Cleared ${repository.storage.formatBytes(freed)} of temporary spool & camera cache.")
        }
    }
}
