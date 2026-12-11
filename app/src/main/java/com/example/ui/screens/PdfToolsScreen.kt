package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.model.MarginPreset
import com.example.data.model.PageOrientation
import com.example.data.model.PaperSize
import com.example.data.model.ProjectType
import com.example.studio.PdfToolkit
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.launch
import java.io.File

enum class PdfToolMode(val label: String) {
    IMG_TO_PDF("Image → PDF"),
    PDF_TO_IMG("PDF → Images"),
    PREVIEW_PRINT("Preview & Print"),
    MERGE("Merge PDFs"),
    SPLIT_ROTATE("Split & Rotate"),
    COMPRESS("Compress PDF")
}

@Composable
fun PdfToolsScreen(
    viewModel: GopiPrintViewModel,
    initialMode: PdfToolMode = PdfToolMode.IMG_TO_PDF,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeMode by remember { mutableStateOf(initialMode) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Select files to process locally offline.") }

    var activePdfFile by remember { mutableStateOf<File?>(null) }
    var activePdfPageCount by remember { mutableIntStateOf(0) }
    var activePreviewPage by remember { mutableIntStateOf(0) }
    var activePreviewBmp by remember { mutableStateOf<Bitmap?>(null) }

    var selectedImages by remember { mutableStateOf<List<File>>(emptyList()) }
    var mergeQueue by remember { mutableStateOf<List<File>>(emptyList()) }
    var pageRangeExpr by remember { mutableStateOf("All") }
    var rotateDeg by remember { mutableIntStateOf(0) }
    var compressQuality by remember { mutableIntStateOf(65) }
    var compressDpi by remember { mutableIntStateOf(130) }
    var paperSize by remember { mutableStateOf(PaperSize.A4) }

    val multiImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(24)) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val files = uris.mapIndexed { idx, uri ->
                    viewModel.repository.storage.copyUriToLocalFile(uri, prefix = "img2pdf_$idx", extension = "jpg")
                }
                selectedImages = files
                statusMsg = "Loaded ${files.size} image(s) for PDF creation."
            }
        }
    }

    val singlePdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val f = viewModel.repository.storage.copyUriToLocalFile(uri, prefix = "doc", extension = "pdf")
                val count = PdfToolkit.getPageCount(f)
                activePdfFile = f
                activePdfPageCount = count
                activePreviewPage = 0
                statusMsg = "Loaded ${f.name} ($count page(s), ${viewModel.repository.storage.formatBytes(f.length())})"
            }
        }
    }

    val multiPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val files = uris.mapIndexed { i, u ->
                    viewModel.repository.storage.copyUriToLocalFile(u, prefix = "merge_$i", extension = "pdf")
                }
                mergeQueue = mergeQueue + files
                statusMsg = "${mergeQueue.size} PDF file(s) queued for merge / batch print."
            }
        }
    }

    LaunchedEffect(activePdfFile, activePreviewPage) {
        val f = activePdfFile ?: return@LaunchedEffect
        activePreviewBmp = PdfToolkit.renderPdfPageBitmap(f, activePreviewPage, 800)
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "PDF Tools Studio",
                subtitle = "100% Offline Local PDF Engine • Zero Cloud Uploads",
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
            // Tool Mode Selector
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PdfToolMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeMode == mode,
                        onClick = { activeMode = mode },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("pdf_tool_tab_${mode.name.lowercase()}")
                    )
                }
            }

            // Status Strip
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (busy) "Processing locally..." else statusMsg,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }

            when (activeMode) {
                PdfToolMode.IMG_TO_PDF -> {
                    SectionHeader("Convert Images to PDF", "${selectedImages.size} selected")
                    Button(
                        onClick = {
                            multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth().testTag("pdf_pick_images_button")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = "Select images")
                        Spacer(Modifier.width(8.dp))
                        Text("Select Images (Up to 24)")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(PaperSize.A4, PaperSize.A5, PaperSize.LETTER, PaperSize.PHOTO_4X6).forEach { sz ->
                            FilterChip(
                                selected = paperSize == sz,
                                onClick = { paperSize = sz },
                                label = { Text(sz.name) }
                            )
                        }
                    }
                    if (selectedImages.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        val out = viewModel.repository.storage.createTimestampedFile(
                                            viewModel.repository.storage.projectsDir, "images_to_pdf", "pdf"
                                        )
                                        PdfToolkit.imagesToPdf(selectedImages, paperSize, PageOrientation.PORTRAIT, MarginPreset.NARROW, out)
                                        activePdfFile = out
                                        activePdfPageCount = selectedImages.size
                                        viewModel.saveStudioProject(
                                            "Images PDF (${selectedImages.size}p)",
                                            ProjectType.PDF_DOC,
                                            out,
                                            "application/pdf",
                                            selectedImages.size,
                                            paperSize.label
                                        )
                                        busy = false
                                        statusMsg = "Created PDF: ${out.name} (${viewModel.repository.storage.formatBytes(out.length())})"
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("pdf_build_from_images_button")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Create PDF")
                            }
                            if (activePdfFile != null) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.openPrintPreview(activePdfFile!!, "application/pdf", activePdfFile!!.nameWithoutExtension)
                                        onOpenPrintPreview()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Print, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Print PDF")
                                }
                            }
                        }
                    }
                }

                PdfToolMode.PDF_TO_IMG -> {
                    SectionHeader("Extract PDF Pages to JPG Images")
                    Button(
                        onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth().testTag("pdf_to_img_select_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Select PDF Document")
                    }
                    if (activePdfFile != null) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val imgs = PdfToolkit.pdfToImages(activePdfFile!!, viewModel.repository.storage.projectsDir, dpi = 180)
                                    imgs.forEachIndexed { idx, file ->
                                        viewModel.saveStudioProject(
                                            "${activePdfFile!!.nameWithoutExtension} Page ${idx + 1}",
                                            ProjectType.PHOTO,
                                            file,
                                            "image/jpeg",
                                            summary = "Extracted from PDF"
                                        )
                                    }
                                    busy = false
                                    statusMsg = "Extracted ${imgs.size} JPG page image(s) into Saved Projects."
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_extract_images_button")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Extract All $activePdfPageCount Page(s) to JPG")
                        }
                    }
                }

                PdfToolMode.PREVIEW_PRINT -> {
                    SectionHeader("Document Viewer & Direct Print")
                    Button(
                        onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth().testTag("pdf_preview_select_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open PDF Document")
                    }
                }

                PdfToolMode.MERGE -> {
                    SectionHeader("Merge Multiple PDFs / Batch Print", "${mergeQueue.size} files")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.weight(1f).testTag("pdf_merge_add_button")
                        ) {
                            Icon(Icons.Default.MergeType, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add PDFs")
                        }
                        if (mergeQueue.isNotEmpty()) {
                            OutlinedButton(onClick = { mergeQueue = emptyList() }) {
                                Text("Clear")
                            }
                        }
                    }
                    mergeQueue.forEachIndexed { idx, f ->
                        Text("${idx + 1}. ${f.name} (${viewModel.repository.storage.formatBytes(f.length())})", style = MaterialTheme.typography.bodySmall)
                    }
                    if (mergeQueue.size >= 2) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val out = viewModel.repository.storage.createTimestampedFile(
                                        viewModel.repository.storage.projectsDir, "merged", "pdf"
                                    )
                                    PdfToolkit.mergePdfs(mergeQueue, out)
                                    val cnt = PdfToolkit.getPageCount(out)
                                    activePdfFile = out
                                    activePdfPageCount = cnt
                                    viewModel.saveStudioProject("Merged PDF (${cnt}p)", ProjectType.PDF_DOC, out, "application/pdf", cnt, "Combined ${mergeQueue.size} PDFs")
                                    busy = false
                                    statusMsg = "Merged into ${out.name} ($cnt pages). Ready to print!"
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_merge_execute_button")
                        ) {
                            Text("Merge ${mergeQueue.size} PDFs Now")
                        }
                    }
                }

                PdfToolMode.SPLIT_ROTATE -> {
                    SectionHeader("Split Pages & Rotate PDF")
                    Button(
                        onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Choose Source PDF")
                    }
                    OutlinedTextField(
                        value = pageRangeExpr,
                        onValueChange = { pageRangeExpr = it },
                        label = { Text("Pages to Keep (e.g. All, 1-3, 5)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 90, 180, 270).forEach { deg ->
                            FilterChip(
                                selected = rotateDeg == deg,
                                onClick = { rotateDeg = deg },
                                label = { Text("${deg}°") },
                                leadingIcon = { Icon(Icons.Default.RotateRight, contentDescription = null) }
                            )
                        }
                    }
                    if (activePdfFile != null) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val out = viewModel.repository.storage.createTimestampedFile(
                                        viewModel.repository.storage.projectsDir, "split_rotated", "pdf"
                                    )
                                    PdfToolkit.splitOrRotatePdf(activePdfFile!!, pageRangeExpr, rotateDeg, out)
                                    val cnt = PdfToolkit.getPageCount(out)
                                    activePdfFile = out
                                    activePdfPageCount = cnt
                                    activePreviewPage = 0
                                    viewModel.saveStudioProject("Edited PDF ($cnt p)", ProjectType.PDF_DOC, out, "application/pdf", cnt, "Range: $pageRangeExpr • Rot: $rotateDeg°")
                                    busy = false
                                    statusMsg = "Exported $cnt page(s) (${out.name})"
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_split_execute_button")
                        ) {
                            Icon(Icons.Default.ContentCut, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Apply Split / Rotation")
                        }
                    }
                }

                PdfToolMode.COMPRESS -> {
                    SectionHeader("Offline PDF Compression")
                    Button(
                        onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Select PDF to Compress")
                    }
                    Text("JPEG Quality: $compressQuality%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = compressQuality.toFloat(), onValueChange = { compressQuality = it.toInt() }, valueRange = 35f..90f)
                    Text("Target DPI: $compressDpi DPI", style = MaterialTheme.typography.bodySmall)
                    Slider(value = compressDpi.toFloat(), onValueChange = { compressDpi = it.toInt() }, valueRange = 96f..220f)
                    if (activePdfFile != null) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val before = activePdfFile!!.length()
                                    val out = viewModel.repository.storage.createTimestampedFile(
                                        viewModel.repository.storage.projectsDir, "compressed", "pdf"
                                    )
                                    PdfToolkit.compressPdf(activePdfFile!!, compressQuality, compressDpi, out)
                                    activePdfFile = out
                                    viewModel.saveStudioProject("Compressed PDF", ProjectType.PDF_DOC, out, "application/pdf", activePdfPageCount, "Compressed locally")
                                    busy = false
                                    statusMsg = "Compressed ${viewModel.repository.storage.formatBytes(before)} → ${viewModel.repository.storage.formatBytes(out.length())}"
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_compress_execute_button")
                        ) {
                            Icon(Icons.Default.Compress, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Compress PDF Locally")
                        }
                    }
                }
            }

            // Active PDF Page Preview + Print Action
            if (activePdfFile != null && activePreviewBmp != null) {
                SectionHeader("Active PDF Preview", "Page ${activePreviewPage + 1} / $activePdfPageCount")
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        Image(
                            bitmap = activePreviewBmp!!.asImageBitmap(),
                            contentDescription = "PDF page preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        enabled = activePreviewPage > 0,
                        onClick = { activePreviewPage-- }
                    ) { Text("Prev") }
                    Text("Page ${activePreviewPage + 1} of $activePdfPageCount", style = MaterialTheme.typography.labelMedium)
                    OutlinedButton(
                        enabled = activePreviewPage + 1 < activePdfPageCount,
                        onClick = { activePreviewPage++ }
                    ) { Text("Next") }
                }

                Button(
                    onClick = {
                        viewModel.openPrintPreview(
                            activePdfFile!!,
                            "application/pdf",
                            activePdfFile!!.nameWithoutExtension
                        )
                        onOpenPrintPreview()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("pdf_send_to_print_preview")
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Open Advanced Print Preview")
                    Spacer(Modifier.width(8.dp))
                    Text("Print Document in Advanced Preview")
                }
            }
        }
    }
}
