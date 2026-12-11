package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrinterTransport
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel

@Composable
fun PrinterSettingsScreen(
    viewModel: GopiPrintViewModel,
    onBack: (() -> Unit)? = null
) {
    val usbPrinters by viewModel.usbPrinters.collectAsStateWithLifecycle()
    val netPrinters by viewModel.networkPrinters.collectAsStateWithLifecycle()
    val savedPrinters by viewModel.savedPrinters.collectAsStateWithLifecycle()
    val allPrinters by viewModel.allAvailablePrinters.collectAsStateWithLifecycle()
    val selectedPrinter by viewModel.selectedPrinter.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearchingPrinters.collectAsStateWithLifecycle()
    val logs by viewModel.discoveryLogs.collectAsStateWithLifecycle()

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("631") }
    var manualPath by remember { mutableStateOf("/ipp/print") }
    var manualName by remember { mutableStateOf("") }
    var testMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var probingManual by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Printer Management",
                subtitle = "USB OTG • Wi-Fi IPP • Wi-Fi Direct • HP Smart Tank 589",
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
            // Top Discovery Banner Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_printer_workstation_1796987399684),
                        contentDescription = "Multifunction ink tank printer workstation",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Independent Discovery Engine", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Discovers real USB OTG & Wi-Fi printers directly. Zero HP Smart, Mopria, or third-party app dependencies.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (isSearching) viewModel.stopPrinterSearch() else viewModel.startPrinterAndScannerSearch()
                                },
                                modifier = Modifier.testTag("printer_search_all_button")
                            ) {
                                if (isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop")
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Search printers", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Search")
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.refreshUsbDevices() },
                                modifier = Modifier.testTag("printer_scan_usb_button")
                            ) {
                                Icon(Icons.Default.Usb, contentDescription = "Refresh USB", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("USB")
                            }
                        }
                    }
                }
            }

            // HP Smart Tank 589 Wi-Fi Direct Quick Connect Helper
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("HP Smart Tank 589 Wi-Fi Direct", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Connect Android Wi-Fi to DIRECT-xx-HP Smart Tank 580, then probe 192.168.223.1 directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !probingManual,
                        onClick = {
                            probingManual = true
                            viewModel.addManualIpPrinter(
                                host = "192.168.223.1",
                                port = 631,
                                resourcePath = "/ipp/print",
                                customName = "HP Smart Tank 589 (Wi-Fi Direct)",
                                transport = PrinterTransport.WIFI_DIRECT
                            ) { ok, msg ->
                                probingManual = false
                                testMessage = ok to msg
                            }
                        },
                        modifier = Modifier.testTag("hp589_wifi_direct_probe")
                    ) {
                        Text("Probe 589")
                    }
                }
            }

            testMessage?.let { (ok, msg) ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = (if (ok) StudioEmerald else StudioCrimson).copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) StudioEmerald else StudioCrimson,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Add Printer by IP Address
            SectionHeader("Add Network Printer by IP", "IPP / Raw 9100")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("Printer IP Address (e.g. 192.168.1.45)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("manual_printer_ip_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it },
                            label = { Text("Port (631 / 9100)") },
                            singleLine = true,
                            modifier = Modifier.weight(0.42f)
                        )
                        OutlinedTextField(
                            value = manualPath,
                            onValueChange = { manualPath = it },
                            label = { Text("IPP Path") },
                            singleLine = true,
                            modifier = Modifier.weight(0.58f)
                        )
                    }
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("Friendly Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !probingManual && manualIp.isNotBlank(),
                        onClick = {
                            probingManual = true
                            viewModel.addManualIpPrinter(
                                host = manualIp,
                                port = manualPort.toIntOrNull() ?: 631,
                                resourcePath = manualPath.ifBlank { "/ipp/print" },
                                customName = manualName
                            ) { ok, msg ->
                                probingManual = false
                                testMessage = ok to msg
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("add_manual_printer_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (probingManual) "Testing Connection..." else "Verify & Add Printer")
                    }
                }
            }

            // Discovered & Saved Printers List
            SectionHeader("Detected & Saved Printers", "${allPrinters.size} device(s)")
            if (allPrinters.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("No USB or Network Printers Found", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Plug in a USB OTG cable or ensure your phone and printer share the same Wi-Fi network, then tap Search. " +
                                "You can also print anytime using the built-in Android Native Print Spooler inside Print Preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                allPrinters.forEach { printer ->
                    val isSelected = selectedPrinter?.id == printer.id
                    val isSaved = savedPrinters.any { it.id == printer.id }
                    val isDefault = savedPrinters.firstOrNull { it.id == printer.id }?.isDefault == true
                    PrinterCardItem(
                        printer = printer,
                        isSelected = isSelected,
                        isDefault = isDefault,
                        isSaved = isSaved,
                        onSelect = { viewModel.selectPrinter(printer) },
                        onSaveDefault = { viewModel.saveAndSelectPrinter(printer, setAsDefault = true) },
                        onTest = {
                            viewModel.testPrinterConnection(printer) { ok, msg ->
                                testMessage = ok to msg
                            }
                        },
                        onDelete = { viewModel.removeSavedPrinter(printer.id) }
                    )
                }
            }

            // Built-in Internal Driver Modules Overview
            SectionHeader("Internal Driver Modules", "${viewModel.installedDrivers().size} active")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    viewModel.installedDrivers().forEach { drv ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Column {
                                Text(drv.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(drv.supportedModelsSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Troubleshooting Guide
            SectionHeader("Troubleshooting & USB Guide")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("• HP Smart Tank 589 (Wi-Fi): Ensure phone and printer are on the same 2.4GHz Wi-Fi. Supports native IPP 2.0 (PDF, PWG Raster, URF, PCLm) & eSCL scanning on :8080 / :443.", style = MaterialTheme.typography.bodySmall)
                    Text("• HP Smart Tank 589 (USB OTG): Uses IPP-over-USB (interface 0x07/0x01/0x04) or PCL3GUI Bulk-OUT. Grant Android USB permission when prompted.", style = MaterialTheme.typography.bodySmall)
                    Text("• Canon, Epson & Brother: Native IPP Everywhere / AirPrint (PDF, PWG, URF, PCLm), Epson ESC/P-R, Brother PCL/IPP, and Canon PIXMA/MAXIFY/imageCLASS IPP & USB.", style = MaterialTheme.typography.bodySmall)
                    Text("• Unsupported Host-Only GDI USB Printers: Printers without IPP-USB, PCL, or ESC/P-R will display an exact VID/PID & CMD diagnostic instead of fake success.", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (logs.isNotEmpty()) {
                SectionHeader("Discovery Diagnostic Log")
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        logs.takeLast(8).forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrinterCardItem(
    printer: DiscoveredPrinter,
    isSelected: Boolean,
    isDefault: Boolean,
    isSaved: Boolean,
    onSelect: () -> Unit,
    onSaveDefault: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit
) {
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
            .clickable(onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = when (printer.transport) {
                        PrinterTransport.USB_OTG -> Icons.Default.Usb
                        PrinterTransport.ANDROID_PRINT -> Icons.Default.Print
                        else -> Icons.Default.Wifi
                    },
                    contentDescription = printer.transport.label,
                    tint = if (printer.isCompatible) StudioEmerald else StudioCrimson
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(printer.name, style = MaterialTheme.typography.titleSmall)
                        if (isDefault) {
                            Icon(Icons.Default.Star, contentDescription = "Default printer", tint = StudioAmber, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        "${printer.transport.label} • ${printer.protocol.label}" +
                            if (printer.hostAddress.isNotBlank()) " • ${printer.hostAddress}:${printer.port}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (printer.supportsScanning) {
                    Icon(Icons.Default.Scanner, contentDescription = "Scanner capable", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }

            if (!printer.isCompatible) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = StudioCrimson, modifier = Modifier.size(16.dp))
                    Text(printer.incompatibilityReason, style = MaterialTheme.typography.bodySmall, color = StudioCrimson)
                }
            } else if (printer.capabilities.compatibilityNote.isNotBlank()) {
                Text(printer.capabilities.compatibilityNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Real IPP Ink / Toner Supply Telemetry & Paper Warnings
            val caps = printer.capabilities
            if (caps.lowPaperWarning || caps.lowInkWarning) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = StudioAmber.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = "Supply warning", tint = StudioAmber, modifier = Modifier.size(16.dp))
                        val warns = buildList {
                            if (caps.lowPaperWarning) add("Low/Empty Paper")
                            if (caps.lowInkWarning) add("Low Ink/Toner")
                        }
                        Text(
                            text = "Printer Alert: ${warns.joinToString(" • ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber
                        )
                    }
                }
            }
            if (caps.inkSupplies.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    caps.inkSupplies.take(4).forEach { ink ->
                        val tint = if (ink.isLow) StudioCrimson else StudioEmerald
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = tint.copy(alpha = 0.12f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(ink.name.take(8), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                Text(
                                    if (ink.levelPercent >= 0) "${ink.levelPercent}%" else "N/A",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onTest) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test")
                }
                Button(onClick = onSaveDefault) {
                    Text(if (isDefault) "Default" else "Set Default")
                }
                if (isSaved) {
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove printer", tint = StudioCrimson)
                    }
                }
            }
        }
    }
}
