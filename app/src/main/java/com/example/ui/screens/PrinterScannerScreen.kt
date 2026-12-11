package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PaperSize
import com.example.data.model.ProjectType
import com.example.data.model.ScanJobSettings
import com.example.studio.ImageStudioEngine
import com.example.studio.PdfToolkit
import com.example.studio.PhotoEditConfig
import com.example.studio.ScanFilterMode
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class HardwareScannedPage(
    val file: File,
    val rotation: Int = 0,
    val autoCropMargin: Boolean = false,
    val autoPerspectiveWarp: Boolean = false
)

@Composable
fun PrinterScannerScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val scanners by viewModel.allAvailableScanners.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearchingPrinters.collectAsStateWithLifecycle()
    val isScanning by viewModel.printerScanBusy.collectAsStateWithLifecycle()
    val scanStatus by viewModel.printerScanStatus.collectAsStateWithLifecycle()
    val lastScannedFile by viewModel.lastPrinterScannedFile.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    var selectedScanner by remember { mutableStateOf<DiscoveredScanner?>(null) }
    var manualIp by remember { mutableStateOf("192.168.223.1") }
    var probeMessage by remember { mutableStateOf<String?>(null) }

    var resolutionDpi by remember { mutableIntStateOf(prefs.scannerDefaultDpi) }
    var colorMode by remember { mutableStateOf(prefs.scannerDefaultColorMode) }
    var paperSize by remember { mutableStateOf(PaperSize.A4) }
    var useAdf by remember { mutableStateOf(false) }

    // Multi-page hardware scan session tray
    val scannedPages = remember { mutableStateListOf<HardwareScannedPage>() }
    var activePageIdx by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingExportFile by remember { mutableStateOf<File?>(null) }

    val saveToDeviceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val src = pendingExportFile
        if (uri != null && src != null) {
            scope.launch {
                val ok = viewModel.repository.storage.exportFileToUri(src, uri)
                probeMessage = if (ok) "Exported multi-page PDF scan to mobile storage." else "Export failed."
            }
        }
    }

    val saveJpgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        val src = pendingExportFile
        if (uri != null && src != null) {
            scope.launch {
                val ok = viewModel.repository.storage.exportFileToUri(src, uri)
                probeMessage = if (ok) "Exported JPG scan to mobile storage." else "Export failed."
            }
        }
    }

    LaunchedEffect(scanners) {
        if (selectedScanner == null && scanners.isNotEmpty()) {
            selectedScanner = scanners.first()
        }
    }

    LaunchedEffect(lastScannedFile) {
        val f = lastScannedFile ?: return@LaunchedEffect
        if (scannedPages.none { it.file.absolutePath == f.absolutePath }) {
            scannedPages.add(HardwareScannedPage(file = f))
            activePageIdx = scannedPages.lastIndex
        }
    }

    suspend fun renderHardwarePage(page: HardwareScannedPage): Bitmap? = withContext(Dispatchers.Default) {
        val loaded = if (page.file.extension.equals("pdf", ignoreCase = true)) {
            PdfToolkit.renderPdfPageBitmap(page.file, 0, 1200)
        } else {
            BitmapFactory.decodeFile(page.file.absolutePath)
        } ?: return@withContext null

        if (page.autoPerspectiveWarp) {
            val corners = ImageStudioEngine.detectDocumentCorners(loaded)
            ImageStudioEngine.warpAndEnhanceDocument(
                source = loaded,
                cornersNormalized = corners,
                filter = ScanFilterMode.MAGIC_ENHANCE,
                rotationDegrees = page.rotation
            ).also { loaded.recycle() }
        } else {
            val crop = if (page.autoCropMargin) 0.06f else 0f
            ImageStudioEngine.applyPhotoEdits(
                loaded,
                PhotoEditConfig(
                    rotationDegrees = page.rotation,
                    cropLeft = crop,
                    cropTop = crop,
                    cropRight = 1f - crop,
                    cropBottom = 1f - crop
                ),
                maxOutputDim = 1400
            ).also { loaded.recycle() }
        }
    }

    val activePage = scannedPages.getOrNull(activePageIdx)
    LaunchedEffect(activePage) {
        previewBitmap = if (activePage != null) renderHardwarePage(activePage) else null
    }

    fun updateActivePage(transform: (HardwareScannedPage) -> HardwareScannedPage) {
        if (activePageIdx in scannedPages.indices) {
            scannedPages[activePageIdx] = transform(scannedPages[activePageIdx])
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Printer Scanner (USB & Wi-Fi)",
                subtitle = "Direct eSCL / AirScan & IPP-USB • Multi-Page & Auto-Warp",
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Discovery & Manual IP Probe Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Discover Multifunction Scanners", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Scans Wi-Fi (_uscan/_uscans) and USB OTG directly without third-party apps.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.startPrinterAndScannerSearch() },
                            modifier = Modifier.testTag("scanner_discover_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Discover scanners", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isSearching) "Searching..." else "Discover")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("Printer IP (HP Wi-Fi Direct: 192.168.223.1)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("scanner_manual_ip_input")
                        )
                        Button(
                            onClick = {
                                probeMessage = "Probing eSCL/AirScan on $manualIp..."
                                viewModel.probeManualScannerIp(manualIp) { _, msg -> probeMessage = msg }
                            },
                            modifier = Modifier.testTag("scanner_probe_ip_button")
                        ) { Text("Probe") }
                    }

                    probeMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Discovered Scanners List
            SectionHeader("Detected Hardware Scanners", "${scanners.size} found")
            if (scanners.isEmpty()) {
                EmptyStudioCard(
                    title = "No Hardware Scanners Detected Yet",
                    message = "Connect your HP Smart Tank 589, Canon, Epson, or Brother eSCL/AirScan printer to Wi-Fi, Wi-Fi Direct (192.168.223.1), or USB OTG, then tap Discover or Probe IP.",
                    icon = Icons.Default.Scanner
                )
            } else {
                scanners.forEach { sc ->
                    val isSelected = selectedScanner?.id == sc.id
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                MaterialTheme.shapes.medium
                            )
                            .clickable { selectedScanner = sc }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (sc.isUsb) Icons.Default.Usb else Icons.Default.Wifi,
                                    contentDescription = sc.protocol.label,
                                    tint = if (sc.isCompatible) StudioEmerald else StudioCrimson
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sc.name, style = MaterialTheme.typography.titleSmall)
                                    Text("${sc.protocol.label} • ${sc.hostAddress}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(
                                text = sc.compatibilityMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (sc.isCompatible) MaterialTheme.colorScheme.onSurfaceVariant else StudioCrimson
                            )
                        }
                    }
                }
            }

            // Scan Settings & Start / Add Page Button
            SectionHeader("Scan Settings")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Resolution (DPI)", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        (selectedScanner?.supportedDpis ?: listOf(150, 200, 300, 600)).forEach { dpi ->
                            FilterChip(selected = resolutionDpi == dpi, onClick = { resolutionDpi = dpi }, label = { Text("$dpi DPI") })
                        }
                    }

                    Text("Colour Mode", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorMode.entries.forEach { mode ->
                            FilterChip(selected = colorMode == mode, onClick = { colorMode = mode }, label = { Text(mode.label) })
                        }
                    }

                    Text("Document Size", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(PaperSize.A4, PaperSize.LETTER, PaperSize.A5).forEach { sz ->
                            FilterChip(selected = paperSize == sz, onClick = { paperSize = sz }, label = { Text(sz.name) })
                        }
                    }

                    if (selectedScanner?.supportsAdf == true) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !useAdf, onClick = { useAdf = false }, label = { Text("Flatbed Glass") })
                            FilterChip(selected = useAdf, onClick = { useAdf = true }, label = { Text("ADF Feeder") })
                        }
                    }

                    Button(
                        onClick = {
                            val target = selectedScanner
                            if (target == null) {
                                probeMessage = "Select or discover a compatible scanner first."
                            } else {
                                viewModel.startHardwareScannerJob(
                                    target,
                                    ScanJobSettings(
                                        resolutionDpi = resolutionDpi,
                                        colorMode = colorMode,
                                        paperSize = paperSize,
                                        useAdf = useAdf,
                                        formatMime = "image/jpeg"
                                    )
                                )
                            }
                        },
                        enabled = !isScanning && selectedScanner != null,
                        modifier = Modifier.fillMaxWidth().testTag("start_hardware_scan_button")
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Scanning from Printer...")
                        } else {
                            Icon(Icons.Default.Scanner, contentDescription = "Start direct printer scan")
                            Spacer(Modifier.width(8.dp))
                            Text(if (scannedPages.isEmpty()) "Start Direct Scan" else "Scan Next Page (${scannedPages.size + 1})")
                        }
                    }

                    if (scanStatus.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = StudioAmber, modifier = Modifier.size(16.dp))
                            Text(scanStatus, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // Multi-Page Scanned Document Session Tray + Auto-Detect Perspective + Export/Print
            if (activePage != null && previewBitmap != null) {
                SectionHeader("Scanned Pages", "${scannedPages.size} page(s) in session")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    scannedPages.forEachIndexed { idx, _ ->
                        FilterChip(
                            selected = idx == activePageIdx,
                            onClick = { activePageIdx = idx },
                            label = { Text("Page ${idx + 1}") },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Remove scanned page",
                                    modifier = Modifier.size(16.dp).clickable {
                                        scannedPages.removeAt(idx)
                                        activePageIdx = activePageIdx.coerceIn(0, (scannedPages.size - 1).coerceAtLeast(0))
                                    }
                                )
                            }
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        Image(
                            bitmap = previewBitmap!!.asImageBitmap(),
                            contentDescription = "Received printer scan preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    OutlinedButton(onClick = { updateActivePage { it.copy(rotation = (it.rotation + 90) % 360) } }) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate scan")
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate 90°")
                    }
                    FilterChip(
                        selected = activePage.autoPerspectiveWarp,
                        onClick = { updateActivePage { it.copy(autoPerspectiveWarp = !it.autoPerspectiveWarp) } },
                        label = { Text("Auto Detect & Perspective") },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = activePage.autoCropMargin,
                        onClick = { updateActivePage { it.copy(autoCropMargin = !it.autoCropMargin) } },
                        label = { Text("Edge Crop") },
                        leadingIcon = { Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val allBmps = scannedPages.mapNotNull { renderHardwarePage(it) }
                                if (allBmps.isNotEmpty()) {
                                    val pdf = viewModel.repository.storage.createTimestampedFile(
                                        viewModel.repository.storage.scansDir, "printer_scan_${allBmps.size}p", "pdf"
                                    )
                                    PdfToolkit.bitmapsToPdf(allBmps, paperSize, pdf)
                                    allBmps.forEach { it.recycle() }
                                    viewModel.saveStudioProject(
                                        "Printer Scan (${scannedPages.size}p)",
                                        ProjectType.PRINTER_SCAN,
                                        pdf,
                                        "application/pdf",
                                        scannedPages.size,
                                        "$resolutionDpi DPI • ${colorMode.label}"
                                    )
                                    pendingExportFile = pdf
                                    saveToDeviceLauncher.launch(pdf.name)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("printer_scan_export_pdf")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF")
                        Spacer(Modifier.width(4.dp))
                        Text("Export PDF (${scannedPages.size}p)")
                    }
                    OutlinedButton(
                        onClick = {
                            val bmp = previewBitmap ?: return@OutlinedButton
                            scope.launch {
                                val jpg = viewModel.repository.storage.saveBitmapAsJpeg(
                                    bmp, dir = viewModel.repository.storage.scansDir, prefix = "printer_scan_export"
                                )
                                pendingExportFile = jpg
                                saveJpgLauncher.launch(jpg.name)
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("printer_scan_export_jpg")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Export JPG")
                        Spacer(Modifier.width(4.dp))
                        Text("Export JPG")
                    }
                }

                Button(
                    onClick = {
                        scope.launch {
                            val allBmps = scannedPages.mapNotNull { renderHardwarePage(it) }
                            if (allBmps.isNotEmpty()) {
                                val pdf = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.spoolDir, "reprint_scan", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(allBmps, paperSize, pdf)
                                allBmps.forEach { it.recycle() }
                                viewModel.openPrintPreview(pdf, "application/pdf", "Printer_Scan_${scannedPages.size}p")
                                onOpenPrintPreview()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("printer_scan_print_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Print scanned document")
                    Spacer(Modifier.width(6.dp))
                    Text("Print All ${scannedPages.size} Scanned Page(s)")
                }
            }
        }
    }
}
