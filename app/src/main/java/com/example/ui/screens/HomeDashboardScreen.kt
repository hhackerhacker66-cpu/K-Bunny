package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AppThemeMode
import com.example.data.model.PrintJobStatus
import com.example.data.model.PrinterTransport
import com.example.ui.components.EasyPrintWordmark
import com.example.ui.components.LivePrintingStatusCard
import com.example.ui.components.MobileActionRowCard
import com.example.ui.components.PrinterStatusPill
import com.example.ui.components.SectionHeader
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.launch

@Composable
fun HomeDashboardScreen(
    viewModel: GopiPrintViewModel,
    onNavigatePhotoStudio: () -> Unit,
    onNavigatePassportStudio: () -> Unit,
    onNavigateIdCardStudio: () -> Unit,
    onNavigatePhotocopyStudio: () -> Unit,
    onNavigatePrintableForms: (FormsStudioTab) -> Unit,
    onNavigateDocScanner: () -> Unit,
    onNavigatePrinterScanner: () -> Unit,
    onNavigatePdfTools: (PdfToolMode) -> Unit,
    onNavigatePrintPreview: () -> Unit,
    onNavigatePrintHistory: () -> Unit,
    onNavigateSavedProjects: () -> Unit,
    onNavigatePrinterSettings: () -> Unit,
    onNavigateAppSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val connStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val selectedPrinter by viewModel.selectedPrinter.collectAsStateWithLifecycle()
    val usbPrinters by viewModel.usbPrinters.collectAsStateWithLifecycle()
    val netPrinters by viewModel.networkPrinters.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearchingPrinters.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()
    val history by viewModel.printHistory.collectAsStateWithLifecycle()
    val projects by viewModel.savedProjects.collectAsStateWithLifecycle()

    val quickDocPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val f = viewModel.repository.storage.copyUriToLocalFile(uri, prefix = "direct_doc", extension = "pdf")
                viewModel.openPrintPreview(f, "application/pdf", f.nameWithoutExtension)
                onNavigatePrintPreview()
            }
        }
    }

    val quickPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val f = viewModel.repository.storage.copyUriToLocalFile(uri, prefix = "direct_photo", extension = "jpg")
                viewModel.openPrintPreview(f, "image/jpeg", f.nameWithoutExtension)
                onNavigatePrintPreview()
            }
        }
    }

    val connectedWifiPrinter = netPrinters.firstOrNull { it.isOnline }
        ?: selectedPrinter?.takeIf {
            it.isOnline && (it.transport == PrinterTransport.WIFI_IPP ||
                it.transport == PrinterTransport.WIFI_DIRECT ||
                it.transport == PrinterTransport.RAW_TCP)
        }
    val connectedUsbPrinter = usbPrinters.firstOrNull { it.isCompatible }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Clean Mobile-First Top Bar (App Emblem + Big Colored EASY PRINT Wordmark + Live Status)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_app_icon_1796987398437),
                            contentDescription = "Easy Print logo",
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column {
                            EasyPrintWordmark(
                                fontSize = 23.sp,
                                onDarkBackground = prefs.themeMode == AppThemeMode.DARK
                            )
                            Text(
                                text = "Direct Wi-Fi & USB Studio • Made by MANIDEEP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    PrinterStatusPill(
                        status = connStatus,
                        printerName = selectedPrinter?.name,
                        onClick = {
                            viewModel.setPrinterDashboardTab(0)
                            onNavigatePrinterSettings()
                        }
                    )
                }
            }
        }

        // Live Printing Status Card (Printer logo, name, document, pages, progress, cancel)
        val runningJobs = activeQueue.filter {
            it.status == PrintJobStatus.SCHEDULED ||
                it.status == PrintJobStatus.PREPARING ||
                it.status == PrintJobStatus.RASTERIZING ||
                it.status == PrintJobStatus.CONNECTING ||
                it.status == PrintJobStatus.PRINTING ||
                it.status == PrintJobStatus.PAUSED ||
                it.status == PrintJobStatus.RETRYING
        }
        if (runningJobs.isNotEmpty()) {
            val topJob = runningJobs.first()
            LivePrintingStatusCard(
                job = topJob,
                onPause = { viewModel.printEngine.pauseJob(topJob.localId) },
                onResume = { viewModel.printEngine.resumeJob(topJob.localId) },
                onCancel = { viewModel.printEngine.cancelJob(topJob.localId) }
            )
        }

        // Real IPP Ink / Paper Supply Warning Banner (only shown when reported by physical printer)
        val caps = selectedPrinter?.capabilities
        if (selectedPrinter != null && caps != null && (caps.lowPaperWarning || caps.lowInkWarning)) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioAmber.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, StudioAmber, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = "Supply alert", tint = StudioAmber, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${selectedPrinter!!.name} Supply Alert", style = MaterialTheme.typography.titleSmall)
                        val alerts = buildList {
                            if (caps.lowPaperWarning) add("Low/Empty Paper")
                            if (caps.lowInkWarning) add("Low Ink/Toner")
                        }
                        Text(alerts.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = onNavigatePrinterSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioAmber)
                    ) { Text("Check") }
                }
            }
        }

        // SEPARATE WI-FI PRINTING & USB PRINTING SECTIONS (Side-by-side compact mobile cards)
        SectionHeader(title = "Connection Modes", badge = "Wi-Fi • USB OTG")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Wi-Fi Printing Card
            ConnectionModeCard(
                title = "Wi-Fi Printing",
                statusText = when {
                    connectedWifiPrinter != null -> "${connectedWifiPrinter.name}\n${connectedWifiPrinter.hostAddress}"
                    isSearching -> "Scanning Wi-Fi..."
                    else -> "Tap to discover or enter IP"
                },
                isConnected = connectedWifiPrinter != null,
                accentColor = MaterialTheme.colorScheme.primary,
                icon = Icons.Default.Wifi,
                actionLabel = if (connectedWifiPrinter != null) "Manage" else "Search",
                testTag = "home_wifi_printing_card",
                onClick = {
                    viewModel.setPrinterDashboardTab(0)
                    onNavigatePrinterSettings()
                },
                onQuickRefresh = {
                    viewModel.setPrinterDashboardTab(0)
                    onNavigatePrinterSettings()
                },
                modifier = Modifier.weight(1f)
            )

            // USB Printing Card (100% Preserved & Separate from Wi-Fi)
            ConnectionModeCard(
                title = "USB Printing",
                statusText = if (connectedUsbPrinter != null) {
                    "${connectedUsbPrinter.name}\nUSB OTG Ready"
                } else {
                    "Plug USB OTG cable\nTap to check USB"
                },
                isConnected = connectedUsbPrinter != null,
                accentColor = StudioEmerald,
                icon = Icons.Default.Usb,
                actionLabel = if (connectedUsbPrinter != null) "Ready" else "USB Setup",
                testTag = "home_usb_printing_card",
                onClick = {
                    viewModel.setPrinterDashboardTab(1)
                    onNavigatePrinterSettings()
                },
                onQuickRefresh = { viewModel.refreshUsbDevices() },
                modifier = Modifier.weight(1f)
            )
        }

        // Clean Stacked Mobile Studio Action Cards
        SectionHeader(title = "Print & Studio Tools", badge = "Offline Native")

        MobileActionRowCard(
            title = "Photos",
            subtitle = "Capture or select photos to print directly",
            icon = Icons.Default.PhotoLibrary,
            accentColor = MaterialTheme.colorScheme.primary,
            testTag = "tile_photo_printing",
            onClick = {
                quickPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )

        MobileActionRowCard(
            title = "Documents",
            subtitle = "Select & print PDF documents via Wi-Fi or USB",
            icon = Icons.Default.Description,
            accentColor = Color(0xFF1D63DC),
            testTag = "tile_direct_print",
            onClick = { quickDocPicker.launch(arrayOf("application/pdf")) }
        )

        MobileActionRowCard(
            title = "Photocopy Studio",
            subtitle = "Crisp B&W Xerox copy & ID Front+Back 2-in-1 on A4",
            icon = Icons.Default.ContentCopy,
            accentColor = StudioEmerald,
            badgeText = "2-in-1",
            testTag = "tile_photocopy_studio",
            onClick = onNavigatePhotocopyStudio
        )

        MobileActionRowCard(
            title = "Forms, Invoice & Notice",
            subtitle = "Ruled paper, calendar, business invoice & Wi-Fi QR signs",
            icon = Icons.Default.ReceiptLong,
            accentColor = Color(0xFF7C3AED),
            badgeText = "Templates",
            testTag = "tile_printable_forms",
            onClick = { onNavigatePrintableForms(FormsStudioTab.PAPER_FORMS) }
        )

        MobileActionRowCard(
            title = "ID Cards",
            subtitle = "ID cards, PAN & Aadhaar front/back layouts",
            icon = Icons.Default.Badge,
            accentColor = Color(0xFF4F46E5),
            testTag = "tile_id_card_studio",
            onClick = onNavigateIdCardStudio
        )

        MobileActionRowCard(
            title = "Passport Photos",
            subtitle = "Standard 35×45mm photo grid on 4×6 or A4",
            icon = Icons.Default.AccountBox,
            accentColor = StudioCyan,
            testTag = "tile_passport_studio",
            onClick = onNavigatePassportStudio
        )

        MobileActionRowCard(
            title = "Hardware Printer Scanner",
            subtitle = "Scan directly from Wi-Fi eSCL / USB printer flatbed",
            icon = Icons.Default.Scanner,
            accentColor = Color(0xFF0D9488),
            testTag = "tile_printer_scanner",
            onClick = onNavigatePrinterScanner
        )

        MobileActionRowCard(
            title = "Document Scanner",
            subtitle = "Camera edge detection, perspective crop & PDF",
            icon = Icons.Default.DocumentScanner,
            accentColor = Color(0xFF0284C7),
            testTag = "tile_doc_scanner",
            onClick = onNavigateDocScanner
        )

        MobileActionRowCard(
            title = "Photo Studio Editor",
            subtitle = "Crop, background replace, brightness & borders",
            icon = Icons.Default.Tune,
            accentColor = StudioAmber,
            testTag = "tile_photo_editing",
            onClick = onNavigatePhotoStudio
        )

        MobileActionRowCard(
            title = "PDF Tools",
            subtitle = "Merge, split, Image to PDF & PDF to Images",
            icon = Icons.Default.PictureAsPdf,
            accentColor = StudioCrimson,
            testTag = "tile_pdf_tools",
            onClick = { onNavigatePdfTools(PdfToolMode.MERGE) }
        )

        // Compact Mobile Utility Footer Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactUtilityChipCard(
                title = "Projects (${projects.size})",
                icon = Icons.Default.FolderSpecial,
                accent = StudioEmerald,
                testTag = "tile_saved_projects",
                onClick = onNavigateSavedProjects,
                modifier = Modifier.weight(1f)
            )
            CompactUtilityChipCard(
                title = "History (${history.size})",
                icon = Icons.Default.History,
                accent = MaterialTheme.colorScheme.primary,
                testTag = "tile_print_history",
                onClick = onNavigatePrintHistory,
                modifier = Modifier.weight(1f)
            )
            CompactUtilityChipCard(
                title = "Themes",
                icon = Icons.Default.Settings,
                accent = Color(0xFF6D28D9),
                testTag = "tile_app_settings",
                onClick = onNavigateAppSettings,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun ConnectionModeCard(
    title: String,
    statusText: String,
    isConnected: Boolean,
    accentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    actionLabel: String,
    testTag: String,
    onClick: () -> Unit,
    onQuickRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor = if (isConnected) StudioEmerald else StudioAmber
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
        modifier = modifier
            .border(
                width = if (isConnected) 1.5.dp else 1.dp,
                color = if (isConnected) accentColor.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = title, tint = accentColor, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = onQuickRefresh,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Refresh $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accentColor.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactUtilityChipCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
