package com.example.data.repository

import android.content.Context
import com.example.data.local.GopiPrintDatabase
import com.example.data.local.LocalStorageManager
import com.example.data.local.PrintJobEntity
import com.example.data.local.SavedPrinterEntity
import com.example.data.local.SavedProjectEntity
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppPreferences
import com.example.data.model.AppThemeMode
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrintQuality
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterTransport
import com.example.data.model.ProjectType
import com.example.data.model.ScannerProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class GopiPrintRepository(context: Context) {

    private val db = GopiPrintDatabase.getInstance(context)
    private val printerDao = db.savedPrinterDao()
    private val historyDao = db.printHistoryDao()
    private val projectDao = db.savedProjectDao()
    private val presetDao = db.printPresetDao()
    private val autoPrintDao = db.autoPrintOrderDao()
    val settingsStore = SettingsDataStore(context)
    val storage = LocalStorageManager(context)

    val savedPrintersFlow: Flow<List<SavedPrinterEntity>> = printerDao.observeAllPrinters()
    val printHistoryFlow: Flow<List<PrintJobEntity>> = historyDao.observeAllJobs()
    val savedProjectsFlow: Flow<List<SavedProjectEntity>> = projectDao.observeAllProjects()
    val savedPresetsFlow: Flow<List<com.example.data.local.PrintPresetEntity>> = presetDao.observeAllPresets()
    val autoPrintOrdersFlow: Flow<List<com.example.data.local.AutoPrintOrderEntity>> = autoPrintDao.observeAllOrders()
    val preferencesFlow: Flow<AppPreferences> = settingsStore.preferencesFlow

    suspend fun insertAutoPrintOrder(order: com.example.data.local.AutoPrintOrderEntity): Long =
        autoPrintDao.insertOrder(order)

    suspend fun getAutoPrintOrderById(id: Long): com.example.data.local.AutoPrintOrderEntity? =
        autoPrintDao.getOrderById(id)

    suspend fun getAutoPrintOrderByCode(code: String): com.example.data.local.AutoPrintOrderEntity? =
        autoPrintDao.getOrderByCode(code)

    suspend fun updateAutoPrintOrderProgress(
        id: Long,
        status: com.example.data.local.AutoPrintOrderStatus,
        message: String,
        paymentConfirmed: Boolean,
        printerName: String = "",
        completedAt: Long = 0L
    ) = autoPrintDao.updateOrderProgress(
        id = id,
        status = status.name,
        message = message,
        paymentConfirmed = paymentConfirmed,
        printerName = printerName,
        completedAt = completedAt
    )

    suspend fun deleteAutoPrintOrder(order: com.example.data.local.AutoPrintOrderEntity) {
        withContext(Dispatchers.IO) {
            runCatching { File(order.localFilePath).delete() }
        }
        autoPrintDao.deleteOrderById(order.id)
    }

    suspend fun clearFinishedAutoPrintOrders() = autoPrintDao.clearFinishedOrders()

    suspend fun savePreset(preset: com.example.data.local.PrintPresetEntity): Long =
        presetDao.insertPreset(preset)

    suspend fun deletePreset(id: Long) = presetDao.deletePresetById(id)

    suspend fun findRecentDuplicateJob(contentHash: String): PrintJobEntity? =
        if (contentHash.isBlank()) null else historyDao.findRecentCompletedByHash(contentHash)

    suspend fun savePrinter(
        printer: DiscoveredPrinter,
        setAsDefault: Boolean = false,
        defaultPaper: PaperSize = PaperSize.A4,
        defaultQuality: PrintQuality = PrintQuality.NORMAL,
        statusNote: String = printer.capabilities.compatibilityNote
    ) {
        if (setAsDefault) {
            printerDao.clearDefaultPrinter()
            settingsStore.updatePreferences { it.copy(defaultPrinterId = printer.id) }
        }
        printerDao.upsertPrinter(
            SavedPrinterEntity(
                id = printer.id,
                name = printer.name,
                model = printer.model,
                transport = printer.transport.name,
                protocol = printer.protocol.name,
                hostAddress = printer.hostAddress,
                port = printer.port,
                resourcePath = printer.resourcePath,
                useTls = printer.useTls,
                usbVendorId = printer.usbVendorId,
                usbProductId = printer.usbProductId,
                usbDeviceName = printer.usbDeviceName,
                supportsScanning = printer.supportsScanning,
                scannerProtocol = printer.scannerProtocol.name,
                scannerBaseUrl = printer.scannerBaseUrl,
                driverId = printer.driverId,
                defaultPaperSize = defaultPaper.name,
                defaultQuality = defaultQuality.name,
                isDefault = setAsDefault,
                lastTestedAt = System.currentTimeMillis(),
                lastStatusMessage = statusNote
            )
        )
    }

    suspend fun setDefaultPrinter(id: String) {
        printerDao.clearDefaultPrinter()
        printerDao.markDefaultPrinter(id)
        settingsStore.updatePreferences { it.copy(defaultPrinterId = id) }
    }

    suspend fun removePrinter(id: String) {
        printerDao.deletePrinterById(id)
    }

    suspend fun recordPrintJob(job: PrintJobEntity): Long = historyDao.insertJob(job)

    suspend fun updatePrintJobStatus(id: Long, status: String, errorMessage: String = "") {
        historyDao.updateJobStatus(id, status, errorMessage)
    }

    suspend fun deletePrintJob(id: Long) = historyDao.deleteJobById(id)

    suspend fun clearPrintHistory() = historyDao.clearAllHistory()

    suspend fun saveProject(
        title: String,
        type: ProjectType,
        file: File,
        mimeType: String,
        pageCount: Int = 1,
        metadataSummary: String = ""
    ): Long {
        return projectDao.insertProject(
            SavedProjectEntity(
                title = title,
                projectType = type.name,
                filePath = file.absolutePath,
                thumbnailPath = file.absolutePath,
                mimeType = mimeType,
                pageCount = pageCount,
                sizeBytes = file.length(),
                metadataSummary = metadataSummary,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteProject(project: SavedProjectEntity) {
        withContext(Dispatchers.IO) {
            runCatching { File(project.filePath).delete() }
        }
        projectDao.deleteProjectById(project.id)
    }

    suspend fun exportLocalBackupJson(): String = withContext(Dispatchers.IO) {
        val prefs = preferencesFlow.first()
        val printers = printerDao.getAllPrintersOnce()
        val root = JSONObject().apply {
            put("app", "EASY PRINT")
            put("creator", "MANIDEEP")
            put("backupVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("preferences", JSONObject().apply {
                put("themeMode", prefs.themeMode.name)
                put("customAccentArgb", prefs.customAccentArgb)
                put("languageCode", prefs.languageCode)
                put("defaultPaperSize", prefs.defaultPaperSize.name)
                put("defaultPrintQuality", prefs.defaultPrintQuality.name)
                put("defaultPrinterId", prefs.defaultPrinterId)
                put("soundNotifications", prefs.soundNotifications)
                put("printNotifications", prefs.printNotifications)
                put("scannerDefaultDpi", prefs.scannerDefaultDpi)
                put("scannerDefaultColorMode", prefs.scannerDefaultColorMode.name)
                put("autoClearTempFiles", prefs.autoClearTempFiles)
            })
            val printerArr = JSONArray()
            printers.forEach { p ->
                printerArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("model", p.model)
                    put("transport", p.transport)
                    put("protocol", p.protocol)
                    put("hostAddress", p.hostAddress)
                    put("port", p.port)
                    put("resourcePath", p.resourcePath)
                    put("useTls", p.useTls)
                    put("usbVendorId", p.usbVendorId)
                    put("usbProductId", p.usbProductId)
                    put("usbDeviceName", p.usbDeviceName)
                    put("supportsScanning", p.supportsScanning)
                    put("scannerProtocol", p.scannerProtocol)
                    put("scannerBaseUrl", p.scannerBaseUrl)
                    put("driverId", p.driverId)
                    put("defaultPaperSize", p.defaultPaperSize)
                    put("defaultQuality", p.defaultQuality)
                    put("isDefault", p.isDefault)
                })
            }
            put("printers", printerArr)
        }
        root.toString(2)
    }

    suspend fun restoreLocalBackupJson(jsonText: String): Int = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        root.optJSONObject("preferences")?.let { p ->
            settingsStore.updatePreferences { current ->
                current.copy(
                    themeMode = runCatching { AppThemeMode.valueOf(p.optString("themeMode")) }.getOrDefault(current.themeMode),
                    customAccentArgb = p.optLong("customAccentArgb", current.customAccentArgb),
                    languageCode = p.optString("languageCode", current.languageCode),
                    defaultPaperSize = runCatching { PaperSize.valueOf(p.optString("defaultPaperSize")) }.getOrDefault(current.defaultPaperSize),
                    defaultPrintQuality = runCatching { PrintQuality.valueOf(p.optString("defaultPrintQuality")) }.getOrDefault(current.defaultPrintQuality),
                    defaultPrinterId = p.optString("defaultPrinterId", current.defaultPrinterId),
                    soundNotifications = p.optBoolean("soundNotifications", current.soundNotifications),
                    printNotifications = p.optBoolean("printNotifications", current.printNotifications),
                    scannerDefaultDpi = p.optInt("scannerDefaultDpi", current.scannerDefaultDpi),
                    scannerDefaultColorMode = runCatching { ColorMode.valueOf(p.optString("scannerDefaultColorMode")) }.getOrDefault(current.scannerDefaultColorMode),
                    autoClearTempFiles = p.optBoolean("autoClearTempFiles", current.autoClearTempFiles)
                )
            }
        }
        var restoredPrinters = 0
        val arr = root.optJSONArray("printers")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                printerDao.upsertPrinter(
                    SavedPrinterEntity(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        model = obj.optString("model", ""),
                        transport = obj.optString("transport", PrinterTransport.WIFI_IPP.name),
                        protocol = obj.optString("protocol", PrinterProtocol.IPP_PDF.name),
                        hostAddress = obj.optString("hostAddress", ""),
                        port = obj.optInt("port", 631),
                        resourcePath = obj.optString("resourcePath", "/ipp/print"),
                        useTls = obj.optBoolean("useTls", false),
                        usbVendorId = obj.optInt("usbVendorId", 0),
                        usbProductId = obj.optInt("usbProductId", 0),
                        usbDeviceName = obj.optString("usbDeviceName", ""),
                        supportsScanning = obj.optBoolean("supportsScanning", false),
                        scannerProtocol = obj.optString("scannerProtocol", ScannerProtocol.UNSUPPORTED.name),
                        scannerBaseUrl = obj.optString("scannerBaseUrl", ""),
                        driverId = obj.optString("driverId", "generic_ipp"),
                        defaultPaperSize = obj.optString("defaultPaperSize", PaperSize.A4.name),
                        defaultQuality = obj.optString("defaultQuality", PrintQuality.NORMAL.name),
                        isDefault = obj.optBoolean("isDefault", false),
                        lastTestedAt = System.currentTimeMillis(),
                        lastStatusMessage = "Restored from local backup"
                    )
                )
                restoredPrinters++
            }
        }
        restoredPrinters
    }
}

fun SavedPrinterEntity.toDiscoveredPrinter(): DiscoveredPrinter = DiscoveredPrinter(
    id = id,
    name = name,
    model = model,
    transport = runCatching { PrinterTransport.valueOf(transport) }.getOrDefault(PrinterTransport.WIFI_IPP),
    protocol = runCatching { PrinterProtocol.valueOf(protocol) }.getOrDefault(PrinterProtocol.IPP_PDF),
    hostAddress = hostAddress,
    port = port,
    resourcePath = resourcePath,
    useTls = useTls,
    usbVendorId = usbVendorId,
    usbProductId = usbProductId,
    usbDeviceName = usbDeviceName,
    isOnline = false,
    lastConnectedAt = lastTestedAt,
    supportsScanning = supportsScanning,
    scannerProtocol = runCatching { ScannerProtocol.valueOf(scannerProtocol) }.getOrDefault(ScannerProtocol.UNSUPPORTED),
    scannerBaseUrl = scannerBaseUrl,
    driverId = driverId
)
