package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.PrintJobStatus
import com.example.ui.components.PrinterStatusPill
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioToolTile
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioNavy
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.launch

private data class DashboardAction(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val tag: String,
    val onClick: () -> Unit
)

@Composable
fun HomeDashboardScreen(
    viewModel: GopiPrintViewModel,
    onNavigatePhotoStudio: () -> Unit,
    onNavigatePassportStudio: () -> Unit,
    onNavigateIdCardStudio: () -> Unit,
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
    val connStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val selectedPrinter by viewModel.selectedPrinter.collectAsStateWithLifecycle()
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

    val printingActions = listOf(
        DashboardAction("Direct Print", "Pick PDF & send via IPP/USB", Icons.Default.Print, StudioCyan, "tile_direct_print") {
            quickDocPicker.launch(arrayOf("application/pdf"))
        },
        DashboardAction("Photo Printing", "Pick photo & print immediately", Icons.Default.PhotoCamera, Color(0xFF2563EB), "tile_photo_printing") {
            quickPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        DashboardAction("Document Printing", "Browse, preview & print PDFs", Icons.Default.Description, Color(0xFF0F766E), "tile_document_printing") {
            onNavigatePdfTools(PdfToolMode.PREVIEW_PRINT)
        },
        DashboardAction("Printer Settings", "USB OTG, Wi-Fi & HP 589", Icons.Default.Tune, StudioNavy, "tile_printer_settings") {
            onNavigatePrinterSettings()
        }
    )

    val studioActions = listOf(
        DashboardAction("Passport Studio", "Face guide, A4 & 4×6 sheets", Icons.Default.AccountBox, Color(0xFF0891B2), "tile_passport_studio") {
            onNavigatePassportStudio()
        },
        DashboardAction("ID Card Studio", "Front/Back, QR & Barcode", Icons.Default.Badge, Color(0xFF4F46E5), "tile_id_card_studio") {
            onNavigateIdCardStudio()
        },
        DashboardAction("Photo Editing", "Crop, backdrop, color & resize", Icons.Default.PhotoFilter, Color(0xFFD97706), "tile_photo_editing") {
            onNavigatePhotoStudio()
        },
        DashboardAction("Saved Projects", "${projects.size} local offline files", Icons.Default.FolderSpecial, StudioEmerald, "tile_saved_projects") {
            onNavigateSavedProjects()
        }
    )

    val scanAndPdfActions = listOf(
        DashboardAction("Document Scanner", "Camera edge detect & warp", Icons.Default.DocumentScanner, Color(0xFF0284C7), "tile_doc_scanner") {
            onNavigateDocScanner()
        },
        DashboardAction("Printer Scanner", "USB & Wi-Fi eSCL AirScan", Icons.Default.Scanner, Color(0xFF059669), "tile_printer_scanner") {
            onNavigatePrinterScanner()
        },
        DashboardAction("PDF Tools", "Merge, split, rotate, compress", Icons.Default.PictureAsPdf, Color(0xFFDC2626), "tile_pdf_tools") {
            onNavigatePdfTools(PdfToolMode.MERGE)
        },
        DashboardAction("Image to PDF", "Combine photos into PDF", Icons.Default.Image, Color(0xFF7C3AED), "tile_image_to_pdf") {
            onNavigatePdfTools(PdfToolMode.IMG_TO_PDF)
        },
        DashboardAction("PDF to Images", "Export PDF pages as JPG", Icons.Default.SettingsApplications, Color(0xFFB45309), "tile_pdf_to_images") {
            onNavigatePdfTools(PdfToolMode.PDF_TO_IMG)
        },
        DashboardAction("Print History", "${history.size} recorded jobs", Icons.Default.History, Color(0xFF334155), "tile_print_history") {
            onNavigatePrintHistory()
        },
        DashboardAction("App Settings", "Themes, storage & backup", Icons.Default.Settings, Color(0xFF475569), "tile_app_settings") {
            onNavigateAppSettings()
        }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Studio Header Banner with Live Printer Connection Status
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(MaterialTheme.shapes.large)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_banner_1796987396947),
                contentDescription = "Gopi Print Studio header banner",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xEB0F172A),
                                Color(0xB80F172A),
                                Color(0x440F172A)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "GOPI PRINT",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Direct Native Printing & Photo Studio • Made by MANIDEEP",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        PrinterStatusPill(
                            status = connStatus,
                            printerName = selectedPrinter?.name,
                            onClick = onNavigatePrinterSettings
                        )
                    }
                    Button(
                        onClick = onNavigatePrinterSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                        modifier = Modifier.testTag("hero_connect_printer_button")
                    ) {
                        Text("Connect")
                    }
                }
            }
        }

        // Real IPP Printer Ink / Paper Supply Warning Banner (only shown when reported by physical printer)
        val caps = selectedPrinter?.capabilities
        if (selectedPrinter != null && caps != null && (caps.lowPaperWarning || caps.lowInkWarning)) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = StudioAmber.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, StudioAmber, MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = "Printer supply warning",
                        tint = StudioAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${selectedPrinter!!.name} Supply Alert",
                            style = MaterialTheme.typography.titleSmall
                        )
                        val alerts = buildList {
                            if (caps.lowPaperWarning) add("Paper tray low or empty")
                            if (caps.lowInkWarning) {
                                val lowNames = caps.inkSupplies.filter { it.isLow }.map { "${it.name} (${it.levelPercent}%)" }
                                add(if (lowNames.isNotEmpty()) "Low ink: ${lowNames.joinToString()}" else "Low ink reported")
                            }
                        }
                        Text(
                            text = alerts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onNavigatePrinterSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioAmber)
                    ) {
                        Text("Check")
                    }
                }
            }
        }

        // Active Print Queue Strip with Pause / Resume / Cancel controls
        val running = activeQueue.filter {
            it.status == PrintJobStatus.SCHEDULED ||
                it.status == PrintJobStatus.PREPARING ||
                it.status == PrintJobStatus.RASTERIZING ||
                it.status == PrintJobStatus.CONNECTING ||
                it.status == PrintJobStatus.PRINTING ||
                it.status == PrintJobStatus.PAUSED ||
                it.status == PrintJobStatus.RETRYING
        }
        if (running.isNotEmpty()) {
            val topJob = running.first()
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${topJob.status.name}: ${topJob.documentName} → ${topJob.printerName}",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (topJob.status == PrintJobStatus.PAUSED) {
                                IconButton(
                                    onClick = { viewModel.printEngine.resumeJob(topJob.localId) },
                                    modifier = Modifier.testTag("home_queue_resume_button")
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Resume print job", tint = StudioEmerald)
                                }
                            } else if (topJob.supportsPauseResume) {
                                IconButton(
                                    onClick = { viewModel.printEngine.pauseJob(topJob.localId) },
                                    modifier = Modifier.testTag("home_queue_pause_button")
                                ) {
                                    Icon(Icons.Default.Pause, contentDescription = "Pause print job", tint = StudioAmber)
                                }
                            }
                            IconButton(
                                onClick = { viewModel.printEngine.cancelJob(topJob.localId) },
                                modifier = Modifier.testTag("home_queue_cancel_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel print job", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    LinearProgressIndicator(progress = { topJob.progress }, modifier = Modifier.fillMaxWidth())
                    Text(topJob.statusDetail, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Responsive Dashboard Sections
        DashboardGridSection("Direct Printing Engine", "HP • Canon • Epson • Brother", printingActions)
        DashboardGridSection("Photo & Identity Studio", "Offline 300 DPI", studioActions)
        DashboardGridSection("Scanners, PDF Tools & Records", "eSCL • Camera • Room", scanAndPdfActions)

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun DashboardGridSection(
    title: String,
    badge: String,
    items: List<DashboardAction>
) {
    SectionHeader(title = title, badge = badge)
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 720.dp -> 4
            maxWidth >= 500.dp -> 3
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { item ->
                        StudioToolTile(
                            title = item.title,
                            subtitle = item.subtitle,
                            icon = item.icon,
                            accentColor = item.accent,
                            testTag = item.tag,
                            onClick = item.onClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
