package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobStatus
import com.example.data.model.PrinterTransport
import com.example.data.repository.toDiscoveredPrinter
import com.example.engine.discovery.WifiPermissionHelper
import com.example.ui.components.LivePrintingStatusCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrinterSettingsScreen(
    viewModel: GopiPrintViewModel,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val selectedTab by viewModel.printerDashboardTab.collectAsStateWithLifecycle()
    val usbPrinters by viewModel.usbPrinters.collectAsStateWithLifecycle()
    val netPrinters by viewModel.networkPrinters.collectAsStateWithLifecycle()
    val savedPrinters by viewModel.savedPrinters.collectAsStateWithLifecycle()
    val selectedPrinter by viewModel.selectedPrinter.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearchingPrinters.collectAsStateWithLifecycle()
    val scanProgress by viewModel.wifiScanProgress.collectAsStateWithLifecycle()
    val discoveryError by viewModel.wifiDiscoveryError.collectAsStateWithLifecycle()
    val wifiSummary by viewModel.wifiSummary.collectAsStateWithLifecycle()
    val logs by viewModel.discoveryLogs.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()

    var hasWifiPerm by remember { mutableStateOf(WifiPermissionHelper.hasDiscoveryPermissions(context)) }
    var permissionDeniedExplicitly by remember { mutableStateOf(false) }

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("631") }
    var manualPath by remember { mutableStateOf("/ipp/print") }
    var manualName by remember { mutableStateOf("") }
    var showAdvancedManual by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var probingManual by remember { mutableStateOf(false) }
    var busyPrinterId by remember { mutableStateOf<String?>(null) }

    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    val wifiPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.all { it }
        hasWifiPerm = allGranted || WifiPermissionHelper.hasDiscoveryPermissions(context)
        if (hasWifiPerm) {
            permissionDeniedExplicitly = false
            viewModel.startPrinterAndScannerSearch(clearExisting = false)
        } else {
            permissionDeniedExplicitly = true
            testMessage = false to "Wi-Fi discovery permission denied. Tap 'Open App Settings' to allow Nearby Devices / Location so Easy Print can find Wi-Fi printers."
        }
    }

    // Automatically trigger Wi-Fi discovery once when opening Wi-Fi tab if permissions are granted
    LaunchedEffect(selectedTab, hasWifiPerm) {
        if (selectedTab == 0) {
            hasWifiPerm = WifiPermissionHelper.hasDiscoveryPermissions(context)
            if (hasWifiPerm && !isSearching && netPrinters.isEmpty()) {
                viewModel.startPrinterAndScannerSearch(clearExisting = false)
            }
        } else {
            viewModel.refreshUsbDevices()
        }
    }

    // Separate Wi-Fi printers vs USB printers cleanly
    val savedWifiPrinters = remember(savedPrinters, netPrinters) {
        val liveIds = netPrinters.map { it.hostAddress }.toSet()
        savedPrinters
            .map { it.toDiscoveredPrinter() }
            .filter {
                it.transport == PrinterTransport.WIFI_IPP ||
                    it.transport == PrinterTransport.WIFI_DIRECT ||
                    it.transport == PrinterTransport.RAW_TCP
            }
            .filterNot { it.hostAddress.isNotBlank() && it.hostAddress in liveIds }
    }

    val connectedWifiPrinter = remember(selectedPrinter, netPrinters) {
        val sel = selectedPrinter?.takeIf {
            it.isOnline && (it.transport == PrinterTransport.WIFI_IPP ||
                it.transport == PrinterTransport.WIFI_DIRECT ||
                it.transport == PrinterTransport.RAW_TCP)
        }
        sel ?: netPrinters.firstOrNull { it.isOnline }
    }

    val savedUsbPrinters = remember(savedPrinters, usbPrinters) {
        val liveIds = usbPrinters.map { it.id }.toSet()
        savedPrinters
            .map { it.toDiscoveredPrinter() }
            .filter { it.transport == PrinterTransport.USB_OTG && it.id !in liveIds }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = if (selectedTab == 0) "Wi-Fi Printer Dashboard" else "USB OTG Printing",
                subtitle = if (selectedTab == 0) wifiSummary else "Direct Android USB Host • Zero Third-Party Apps",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = {
                            if (selectedTab == 0) {
                                hasWifiPerm = WifiPermissionHelper.hasDiscoveryPermissions(context)
                                if (!hasWifiPerm) {
                                    wifiPermissionLauncher.launch(WifiPermissionHelper.requiredDiscoveryPermissions())
                                } else {
                                    viewModel.startPrinterAndScannerSearch(clearExisting = true)
                                }
                            } else {
                                viewModel.refreshUsbDevices()
                            }
                        },
                        modifier = Modifier.testTag("printer_dashboard_refresh_action")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh printer list")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Segmented Wi-Fi Printing / USB Printing Switcher (keeps both methods cleanly separated)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(2.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ModeSegmentButton(
                        label = "Wi-Fi (${netPrinters.size})",
                        icon = Icons.Default.Wifi,
                        selected = selectedTab == 0,
                        testTag = "tab_wifi_printers",
                        onClick = { viewModel.setPrinterDashboardTab(0) },
                        modifier = Modifier.weight(1f)
                    )
                    ModeSegmentButton(
                        label = "USB OTG (${usbPrinters.size})",
                        icon = Icons.Default.Usb,
                        selected = selectedTab == 1,
                        testTag = "tab_usb_printers",
                        onClick = { viewModel.setPrinterDashboardTab(1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Live Printing Status Card if any job is active
            val activeJob = activeQueue.firstOrNull {
                it.status == PrintJobStatus.PREPARING ||
                    it.status == PrintJobStatus.RASTERIZING ||
                    it.status == PrintJobStatus.CONNECTING ||
                    it.status == PrintJobStatus.PRINTING ||
                    it.status == PrintJobStatus.PAUSED ||
                    it.status == PrintJobStatus.RETRYING ||
                    it.status == PrintJobStatus.SCHEDULED
            }
            if (activeJob != null) {
                LivePrintingStatusCard(
                    job = activeJob,
                    onPause = { viewModel.printEngine.pauseJob(activeJob.localId) },
                    onResume = { viewModel.printEngine.resumeJob(activeJob.localId) },
                    onCancel = { viewModel.printEngine.cancelJob(activeJob.localId) }
                )
            }

            // Feedback Banner (Test / Connect / Error)
            testMessage?.let { (ok, msg) ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = (if (ok) StudioEmerald else StudioCrimson).copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, (if (ok) StudioEmerald else StudioCrimson).copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (ok) StudioEmerald else StudioCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) StudioEmerald else StudioCrimson
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                // =====================================================================
                // WI-FI PRINTER DASHBOARD
                // =====================================================================

                // 1. Android 12–16 Permission Card (Never silently fail!)
                if (!hasWifiPerm || permissionDeniedExplicitly) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioAmber.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, StudioAmber, RoundedCornerShape(16.dp))
                            .testTag("wifi_permission_banner")
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Security, contentDescription = "Permission required", tint = StudioAmber)
                                Text("Wi-Fi Discovery Permission Required", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = WifiPermissionHelper.permissionRationaleText(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        wifiPermissionLauncher.launch(WifiPermissionHelper.requiredDiscoveryPermissions())
                                    },
                                    modifier = Modifier.testTag("grant_wifi_permission_button")
                                ) {
                                    Text("Allow Wi-Fi Discovery")
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching { context.startActivity(WifiPermissionHelper.createAppSettingsIntent(context)) }
                                    },
                                    modifier = Modifier.testTag("open_app_settings_button")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("App Settings")
                                }
                            }
                        }
                    }
                }

                // 2. Search Nearby Wi-Fi Printers Card (mDNS + DNS-SD + IPP + Subnet Sweep)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Search Nearby Wi-Fi Printers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    wifiSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    if (isSearching) {
                                        viewModel.stopPrinterSearch()
                                    } else {
                                        hasWifiPerm = WifiPermissionHelper.hasDiscoveryPermissions(context)
                                        if (!hasWifiPerm) {
                                            wifiPermissionLauncher.launch(WifiPermissionHelper.requiredDiscoveryPermissions())
                                        } else {
                                            viewModel.startPrinterAndScannerSearch(clearExisting = true)
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("printer_search_all_button")
                            ) {
                                if (isSearching) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop")
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Rescan Wi-Fi printers", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Rescan")
                                }
                            }
                        }

                        if (isSearching) {
                            LinearProgressIndicator(
                                progress = { scanProgress.coerceIn(0.05f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                            )
                            Text(
                                "Scanning mDNS/DNS-SD, IPP/IPPS, Wi-Fi Direct gateways & active Wi-Fi subnet...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        discoveryError?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StudioCrimson.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = StudioCrimson, modifier = Modifier.size(16.dp))
                                        Text(err, style = MaterialTheme.typography.bodySmall, color = StudioCrimson)
                                    }
                                    if (err.contains("permission", ignoreCase = true) || err.contains("EPERM", ignoreCase = true)) {
                                        TextButton(onClick = {
                                            runCatching { context.startActivity(WifiPermissionHelper.createAppSettingsIntent(context)) }
                                        }) {
                                            Text("Open Android App Settings → Permissions → Nearby devices")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Connected Wi-Fi Printer Section
                SectionHeader("Connected Wi-Fi Printer", if (connectedWifiPrinter != null) "Online" else "None")
                if (connectedWifiPrinter != null) {
                    val isDefault = savedPrinters.firstOrNull { it.id == connectedWifiPrinter.id }?.isDefault == true
                    WifiPrinterCard(
                        printer = connectedWifiPrinter,
                        isConnected = true,
                        isSelected = selectedPrinter?.id == connectedWifiPrinter.id,
                        isDefault = isDefault,
                        isSaved = savedPrinters.any { it.id == connectedWifiPrinter.id },
                        isBusy = busyPrinterId == connectedWifiPrinter.id,
                        lastConnectedLabel = if (connectedWifiPrinter.lastConnectedAt > 0L) {
                            dateFmt.format(Date(connectedWifiPrinter.lastConnectedAt))
                        } else "Just now",
                        onSelect = { viewModel.selectPrinter(connectedWifiPrinter) },
                        onConnectOrReconnect = {
                            busyPrinterId = connectedWifiPrinter.id
                            viewModel.connectOrReconnectWifiPrinter(connectedWifiPrinter) { ok, msg ->
                                busyPrinterId = null
                                testMessage = ok to msg
                            }
                        },
                        onDisconnect = {
                            viewModel.disconnectWifiPrinter(connectedWifiPrinter)
                            testMessage = true to "Disconnected from ${connectedWifiPrinter.name}."
                        },
                        onTest = {
                            busyPrinterId = connectedWifiPrinter.id
                            viewModel.testPrinterConnection(connectedWifiPrinter) { ok, msg ->
                                busyPrinterId = null
                                testMessage = ok to msg
                            }
                        },
                        onDelete = { viewModel.removeSavedPrinter(connectedWifiPrinter.id) }
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    ) {
                        Text(
                            "No Wi-Fi printer currently connected. Select a discovered printer below or connect by IP address.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                // 4. Available Nearby Wi-Fi Printers (Real discovered printers only)
                SectionHeader("Available Nearby Printers", "${netPrinters.size} found")
                if (netPrinters.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                if (isSearching) "Searching your Wi-Fi network..." else "No Nearby Wi-Fi Printers Discovered",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Make sure the printer is switched ON and connected to the same Wi-Fi router (or connect your phone to the printer's Wi-Fi Direct hotspot), then tap Rescan or enter its IP below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    netPrinters.forEach { printer ->
                        val isDefault = savedPrinters.firstOrNull { it.id == printer.id }?.isDefault == true
                        WifiPrinterCard(
                            printer = printer,
                            isConnected = printer.isOnline,
                            isSelected = selectedPrinter?.id == printer.id,
                            isDefault = isDefault,
                            isSaved = savedPrinters.any { it.id == printer.id },
                            isBusy = busyPrinterId == printer.id,
                            lastConnectedLabel = if (printer.lastConnectedAt > 0L) dateFmt.format(Date(printer.lastConnectedAt)) else "Discovered now",
                            onSelect = { viewModel.selectPrinter(printer) },
                            onConnectOrReconnect = {
                                busyPrinterId = printer.id
                                viewModel.connectOrReconnectWifiPrinter(printer) { ok, msg ->
                                    busyPrinterId = null
                                    testMessage = ok to msg
                                }
                            },
                            onDisconnect = { viewModel.disconnectWifiPrinter(printer) },
                            onTest = {
                                busyPrinterId = printer.id
                                viewModel.testPrinterConnection(printer) { ok, msg ->
                                    busyPrinterId = null
                                    testMessage = ok to msg
                                }
                            },
                            onDelete = { viewModel.removeSavedPrinter(printer.id) }
                        )
                    }
                }

                // 5. Previously Connected (Saved) Wi-Fi Printers
                if (savedWifiPrinters.isNotEmpty()) {
                    SectionHeader("Previously Connected Wi-Fi Printers", "${savedWifiPrinters.size} saved")
                    savedWifiPrinters.forEach { printer ->
                        val isDefault = savedPrinters.firstOrNull { it.id == printer.id }?.isDefault == true
                        WifiPrinterCard(
                            printer = printer,
                            isConnected = false,
                            isSelected = selectedPrinter?.id == printer.id,
                            isDefault = isDefault,
                            isSaved = true,
                            isBusy = busyPrinterId == printer.id,
                            lastConnectedLabel = if (printer.lastConnectedAt > 0L) dateFmt.format(Date(printer.lastConnectedAt)) else "Previously saved",
                            onSelect = { viewModel.selectPrinter(printer) },
                            onConnectOrReconnect = {
                                busyPrinterId = printer.id
                                viewModel.connectOrReconnectWifiPrinter(printer) { ok, msg ->
                                    busyPrinterId = null
                                    testMessage = ok to msg
                                }
                            },
                            onDisconnect = { viewModel.disconnectWifiPrinter(printer) },
                            onTest = {
                                busyPrinterId = printer.id
                                viewModel.testPrinterConnection(printer) { ok, msg ->
                                    busyPrinterId = null
                                    testMessage = ok to msg
                                }
                            },
                            onDelete = { viewModel.removeSavedPrinter(printer.id) }
                        )
                    }
                }

                // 6. Manual IP Wi-Fi Printer Connection (Auto-checks availability & protocol!)
                SectionHeader("Manual IP Connection", "Auto-Detect IPP / IPPS / 9100")
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("Printer IP Address (e.g. 192.168.1.45)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("manual_printer_ip_input")
                        )
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = { manualName = it },
                            label = { Text("Printer Name (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(onClick = { showAdvancedManual = !showAdvancedManual }) {
                            Text(if (showAdvancedManual) "Hide Advanced Port & IPP Path" else "Advanced Port & IPP Path (Optional)")
                        }
                        if (showAdvancedManual) {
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
                        }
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
                            if (probingManual) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Checking Printer & Protocol...")
                            } else {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Check & Connect Printer")
                            }
                        }
                    }
                }

                // HP Smart Tank 589 Wi-Fi Direct Quick Probe Helper
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("HP Smart Tank 589 Wi-Fi Direct", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Connect phone Wi-Fi to DIRECT-xx-HP Smart Tank 580, then probe 192.168.223.1 directly.",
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
            } else {
                // =====================================================================
                // USB OTG PRINTING SECTION (100% Preserved & Unchanged Functionality)
                // =====================================================================
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Native Android USB Host Printing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Connect your printer via USB OTG cable. Supports IPP-over-USB, HP PCL3GUI, Canon/Brother/Epson ESC/P-R.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.refreshUsbDevices() },
                            modifier = Modifier.testTag("printer_scan_usb_button")
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = "Scan USB", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan USB")
                        }
                    }
                }

                SectionHeader("Attached USB Printers", "${usbPrinters.size} connected")
                if (usbPrinters.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No USB Printer Detected", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Plug in your USB OTG adapter and printer USB cable, switch the printer ON, and tap Scan USB.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    usbPrinters.forEach { printer ->
                        val isDefault = savedPrinters.firstOrNull { it.id == printer.id }?.isDefault == true
                        UsbPrinterCard(
                            printer = printer,
                            isSelected = selectedPrinter?.id == printer.id,
                            isDefault = isDefault,
                            isSaved = savedPrinters.any { it.id == printer.id },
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

                if (savedUsbPrinters.isNotEmpty()) {
                    SectionHeader("Previously Saved USB Printers", "${savedUsbPrinters.size}")
                    savedUsbPrinters.forEach { printer ->
                        UsbPrinterCard(
                            printer = printer,
                            isSelected = selectedPrinter?.id == printer.id,
                            isDefault = savedPrinters.firstOrNull { it.id == printer.id }?.isDefault == true,
                            isSaved = true,
                            onSelect = { viewModel.selectPrinter(printer) },
                            onSaveDefault = { viewModel.saveAndSelectPrinter(printer, setAsDefault = true) },
                            onTest = {
                                viewModel.testPrinterConnection(printer) { ok, msg -> testMessage = ok to msg }
                            },
                            onDelete = { viewModel.removeSavedPrinter(printer.id) }
                        )
                    }
                }
            }

            // Internal Driver Modules Overview
            SectionHeader("Internal Driver Modules", "${viewModel.installedDrivers().size} active")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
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

            if (logs.isNotEmpty()) {
                SectionHeader("Network Discovery Diagnostic Log")
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        logs.takeLast(10).forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WifiPrinterCard(
    printer: DiscoveredPrinter,
    isConnected: Boolean,
    isSelected: Boolean,
    isDefault: Boolean,
    isSaved: Boolean,
    isBusy: Boolean,
    lastConnectedLabel: String,
    onSelect: () -> Unit,
    onConnectOrReconnect: () -> Unit,
    onDisconnect: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit
) {
    val statusColor = if (isConnected) StudioEmerald else StudioCrimson
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                if (isSelected) 2.dp else 1.dp,
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(statusColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = "Wi-Fi printer", tint = statusColor)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(printer.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (isDefault) {
                            Icon(Icons.Default.Star, contentDescription = "Default", tint = StudioAmber, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = "${printer.model.ifBlank { printer.protocol.label }} • IP ${printer.hostAddress}:${printer.port}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                        Text(
                            text = "${if (isConnected) "Connected" else "Disconnected"} • Last: $lastConnectedLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor
                        )
                    }
                }
                if (printer.supportsScanning) {
                    Icon(Icons.Default.Scanner, contentDescription = "Scanner ready", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }

            if (printer.capabilities.compatibilityNote.isNotBlank()) {
                Text(printer.capabilities.compatibilityNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Real IPP Supply Warnings & Ink Levels
            val caps = printer.capabilities
            if (caps.lowPaperWarning || caps.lowInkWarning) {
                Surface(shape = RoundedCornerShape(10.dp), color = StudioAmber.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = StudioAmber, modifier = Modifier.size(15.dp))
                        val warns = buildList {
                            if (caps.lowPaperWarning) add("Low/Empty Paper")
                            if (caps.lowInkWarning) add("Low Ink/Toner")
                        }
                        Text("Printer Alert: ${warns.joinToString(" • ")}", style = MaterialTheme.typography.labelSmall, color = StudioAmber)
                    }
                }
            }
            if (caps.inkSupplies.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    caps.inkSupplies.take(4).forEach { ink ->
                        val tint = if (ink.isLow) StudioCrimson else StudioEmerald
                        Surface(shape = RoundedCornerShape(8.dp), color = tint.copy(alpha = 0.12f), modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(ink.name.take(8), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                Text(if (ink.levelPercent >= 0) "${ink.levelPercent}%" else "N/A", style = MaterialTheme.typography.labelSmall, color = tint)
                            }
                        }
                    }
                }
            }

            // Actions: Connect / Reconnect, Test Connection, Disconnect, Remove
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = !isBusy,
                    onClick = onConnectOrReconnect,
                    modifier = Modifier.testTag("wifi_connect_button_${printer.hostAddress}")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(if (isConnected) "Reconnect" else "Connect")
                    }
                }
                OutlinedButton(enabled = !isBusy, onClick = onTest) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test")
                }
                if (isConnected) {
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = onDisconnect,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioCrimson)
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = "Disconnect", modifier = Modifier.size(14.dp))
                    }
                }
                if (isSaved) {
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove saved printer", tint = StudioCrimson)
                    }
                }
            }
        }
    }
}

@Composable
private fun UsbPrinterCard(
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
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                if (isSelected) 2.dp else 1.dp,
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = Icons.Default.Usb,
                    contentDescription = "USB printer",
                    tint = if (printer.isCompatible) StudioEmerald else StudioCrimson
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(printer.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (isDefault) {
                            Icon(Icons.Default.Star, contentDescription = "Default printer", tint = StudioAmber, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        "${printer.transport.label} • ${printer.protocol.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onTest) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test USB")
                }
                Button(onClick = onSaveDefault) {
                    Text(if (isDefault) "Default" else "Set Default")
                }
                if (isSaved) {
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove USB printer", tint = StudioCrimson)
                    }
                }
            }
        }
    }
}
