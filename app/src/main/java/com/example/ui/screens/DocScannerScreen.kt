package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.PaperSize
import com.example.data.model.ProjectType
import com.example.studio.ImageStudioEngine
import com.example.studio.PdfToolkit
import com.example.studio.ScanFilterMode
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class ScannedDocPage(
    val id: Long,
    val rawBitmap: Bitmap,
    val corners: List<Pair<Float, Float>>,
    val filter: ScanFilterMode = ScanFilterMode.MAGIC_ENHANCE,
    val rotation: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1.05f
)

@Composable
fun DocScannerScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val pages = remember { mutableStateListOf<ScannedDocPage>() }
    var activeIndex by remember { mutableIntStateOf(0) }
    var processedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var pendingCamFile by remember { mutableStateOf<File?>(null) }
    var edgeTrim by remember { mutableFloatStateOf(0f) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun addBitmapPage(bmp: Bitmap) {
        scope.launch(Dispatchers.Default) {
            val detected = ImageStudioEngine.detectDocumentCorners(bmp)
            withContext(Dispatchers.Main) {
                pages.add(
                    ScannedDocPage(
                        id = System.currentTimeMillis(),
                        rawBitmap = bmp,
                        corners = detected
                    )
                )
                activeIndex = pages.lastIndex
                edgeTrim = 0f
                statusMsg = "Auto-detected document edges on page ${pages.size}"
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCamFile
        if (ok && file != null && file.exists()) {
            scope.launch(Dispatchers.IO) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) addBitmapPage(bmp)
            }
        }
    }

    val cameraPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = viewModel.repository.storage.createTimestampedFile(viewModel.repository.storage.cameraDir, "doc_cam", "jpg")
            pendingCamFile = f
            takePicture.launch(viewModel.repository.storage.getFileProviderUri(f))
        } else {
            statusMsg = "Camera permission denied. You can also import a photo from Gallery."
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) addBitmapPage(bmp)
            }
        }
    }

    val activePage = pages.getOrNull(activeIndex)

    LaunchedEffect(activePage, edgeTrim) {
        val pg = activePage
        if (pg == null) {
            processedPreview = null
            return@LaunchedEffect
        }
        val adjustedCorners = listOf(
            (pg.corners[0].first + edgeTrim).coerceIn(0f, 0.4f) to (pg.corners[0].second + edgeTrim).coerceIn(0f, 0.4f),
            (pg.corners[1].first - edgeTrim).coerceIn(0.6f, 1f) to (pg.corners[1].second + edgeTrim).coerceIn(0f, 0.4f),
            (pg.corners[2].first - edgeTrim).coerceIn(0.6f, 1f) to (pg.corners[2].second - edgeTrim).coerceIn(0.6f, 1f),
            (pg.corners[3].first + edgeTrim).coerceIn(0f, 0.4f) to (pg.corners[3].second - edgeTrim).coerceIn(0.6f, 1f)
        )
        processedPreview = withContext(Dispatchers.Default) {
            ImageStudioEngine.warpAndEnhanceDocument(
                source = pg.rawBitmap,
                cornersNormalized = adjustedCorners,
                filter = pg.filter,
                rotationDegrees = pg.rotation,
                brightness = pg.brightness,
                contrast = pg.contrast
            )
        }
    }

    fun updateActive(transform: (ScannedDocPage) -> ScannedDocPage) {
        if (activeIndex in pages.indices) {
            pages[activeIndex] = transform(pages[activeIndex])
        }
    }

    suspend fun renderAllPagesToBitmaps(): List<Bitmap> = withContext(Dispatchers.Default) {
        pages.map { pg ->
            ImageStudioEngine.warpAndEnhanceDocument(
                source = pg.rawBitmap,
                cornersNormalized = pg.corners,
                filter = pg.filter,
                rotationDegrees = pg.rotation,
                brightness = pg.brightness,
                contrast = pg.contrast
            )
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Document Scanner",
                subtitle = "Edge Detection • Perspective Warp • Multi-Page PDF",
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Capture / Import Buttons
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            val f = viewModel.repository.storage.createTimestampedFile(
                                viewModel.repository.storage.cameraDir, "doc_cam", "jpg"
                            )
                            pendingCamFile = f
                            takePicture.launch(viewModel.repository.storage.getFileProviderUri(f))
                        } else {
                            cameraPerm.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("doc_scanner_capture_button")
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = "Scan page with camera")
                    Spacer(Modifier.width(6.dp))
                    Text(if (pages.isEmpty()) "Scan Page" else "Add Page")
                }
                OutlinedButton(
                    onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f).testTag("doc_scanner_import_button")
                ) {
                    Icon(Icons.Default.Image, contentDescription = "Import document image")
                    Spacer(Modifier.width(6.dp))
                    Text("Import Photo")
                }
            }

            if (activePage == null) {
                EmptyStudioCard(
                    title = "Mobile Camera Document Scanner",
                    message = "Capture single or multi-page documents using your camera. EASY PRINT automatically detects document edges, corrects perspective, enhances legibility, and exports to PDF/JPG or prints directly.",
                    icon = Icons.Default.DocumentScanner
                )
            } else {
                // Multi-page tray
                SectionHeader("Scanned Pages", "${pages.size} page(s)")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pages.forEachIndexed { idx, _ ->
                        FilterChip(
                            selected = idx == activeIndex,
                            onClick = { activeIndex = idx },
                            label = { Text("Page ${idx + 1}") },
                            trailingIcon = if (pages.size > 1) {
                                {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Remove page ${idx + 1}",
                                        modifier = Modifier.size(16.dp).clickable {
                                            pages.removeAt(idx)
                                            activeIndex = activeIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                        }
                                    )
                                }
                            } else null
                        )
                    }
                }

                // Live Warped & Filtered Document Preview
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        processedPreview?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Scanned document page preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                statusMsg?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                // Filters
                SectionHeader("Document Filter")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScanFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = activePage.filter == mode,
                            onClick = { updateActive { it.copy(filter = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }

                // Crop, Rotate, Brightness, Contrast
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Geometry & Tone", style = MaterialTheme.typography.titleSmall)
                            Row {
                                IconButton(onClick = {
                                    val redetected = ImageStudioEngine.detectDocumentCorners(activePage.rawBitmap)
                                    updateActive { it.copy(corners = redetected) }
                                    edgeTrim = 0f
                                    statusMsg = "Re-ran automatic edge detection."
                                }) {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = "Auto detect edges")
                                }
                                IconButton(onClick = {
                                    updateActive { it.copy(rotation = (it.rotation + 90) % 360) }
                                }) {
                                    Icon(Icons.Default.RotateRight, contentDescription = "Rotate page 90 degrees")
                                }
                            }
                        }
                        Text("Perspective Crop Trim: ${(edgeTrim * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = edgeTrim, onValueChange = { edgeTrim = it }, valueRange = 0f..0.2f)
                        Text("Brightness: ${activePage.brightness.toInt()}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = activePage.brightness,
                            onValueChange = { v -> updateActive { it.copy(brightness = v) } },
                            valueRange = -60f..60f
                        )
                        Text("Contrast: ${String.format("%.2f", activePage.contrast)}x", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = activePage.contrast,
                            onValueChange = { v -> updateActive { it.copy(contrast = v) } },
                            valueRange = 0.6f..1.8f
                        )
                    }
                }

                // Export PDF, Save JPG, Share, Print Direct
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val rendered = renderAllPagesToBitmaps()
                                val pdfFile = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.scansDir, "doc_scan", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(rendered, PaperSize.A4, pdfFile)
                                rendered.forEach { it.recycle() }
                                viewModel.saveStudioProject(
                                    title = "Scanned Doc (${pages.size}p)",
                                    type = ProjectType.DOC_SCAN,
                                    file = pdfFile,
                                    mimeType = "application/pdf",
                                    pageCount = pages.size,
                                    summary = "${activePage.filter.label} • Multi-page PDF"
                                )
                                statusMsg = "Saved multi-page PDF (${pdfFile.name})"
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("doc_scanner_save_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Save PDF")
                        Spacer(Modifier.width(4.dp))
                        Text("Save PDF")
                    }
                    OutlinedButton(
                        onClick = {
                            val bmp = processedPreview ?: return@OutlinedButton
                            scope.launch {
                                val jpg = viewModel.repository.storage.saveBitmapAsJpeg(
                                    bmp, dir = viewModel.repository.storage.scansDir, prefix = "doc_page"
                                )
                                viewModel.saveStudioProject(
                                    title = "Scanned Page ${activeIndex + 1}",
                                    type = ProjectType.DOC_SCAN,
                                    file = jpg,
                                    mimeType = "image/jpeg",
                                    summary = activePage.filter.label
                                )
                                statusMsg = "Saved JPG: ${jpg.name}"
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("doc_scanner_save_jpg_button")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = "Save JPG")
                        Spacer(Modifier.width(4.dp))
                        Text("Save JPG")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val rendered = renderAllPagesToBitmaps()
                                val pdfFile = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.scansDir, "share_scan", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(rendered, PaperSize.A4, pdfFile)
                                rendered.forEach { it.recycle() }
                                val uri = viewModel.repository.storage.getFileProviderUri(pdfFile)
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, "Share Scanned PDF"))
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("doc_scanner_share_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share scanned PDF")
                        Spacer(Modifier.width(6.dp))
                        Text("Share PDF")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val rendered = renderAllPagesToBitmaps()
                                val pdfFile = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.spoolDir, "scan_print", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(rendered, PaperSize.A4, pdfFile)
                                rendered.forEach { it.recycle() }
                                viewModel.openPrintPreview(pdfFile, "application/pdf", "Scanned_Doc_${pages.size}p")
                                onOpenPrintPreview()
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("doc_scanner_print_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = "Print scanned document")
                        Spacer(Modifier.width(6.dp))
                        Text("Print Now")
                    }
                }
            }
        }
    }
}
