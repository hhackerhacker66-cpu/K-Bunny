package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ColorMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintSettings
import com.example.data.model.ProjectType
import com.example.studio.PhotocopyFilter
import com.example.studio.TemplateDocumentEngine
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class PhotocopyMode(val label: String) {
    SINGLE_PAGE("Single Document"),
    ID_TWO_IN_ONE("ID 2-in-1 (Front+Back)")
}

private enum class CaptureTarget {
    SINGLE, ID_FRONT, ID_BACK
}

@Composable
fun PhotocopyScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit,
    onOpenHardwareScanner: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(PhotocopyMode.SINGLE_PAGE) }
    var filter by remember { mutableStateOf(PhotocopyFilter.BW_XEROX) }
    var paperSize by remember { mutableStateOf(PaperSize.A4) }
    var copies by remember { mutableIntStateOf(1) }
    var darkness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1.05f) }
    var singleRotation by remember { mutableIntStateOf(0) }
    var frontRotation by remember { mutableIntStateOf(0) }
    var backRotation by remember { mutableIntStateOf(0) }
    var showCutGuides by remember { mutableStateOf(true) }

    var singleBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var idFrontBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var idBackBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewSheet by remember { mutableStateOf<Bitmap?>(null) }

    var pendingCaptureTarget by remember { mutableStateOf(CaptureTarget.SINGLE) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun assignBitmap(target: CaptureTarget, bmp: Bitmap) {
        when (target) {
            CaptureTarget.SINGLE -> singleBitmap = bmp
            CaptureTarget.ID_FRONT -> idFrontBitmap = bmp
            CaptureTarget.ID_BACK -> idBackBitmap = bmp
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCameraFile
        if (ok && file != null && file.exists()) {
            scope.launch(Dispatchers.IO) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    withContext(Dispatchers.Main) {
                        assignBitmap(pendingCaptureTarget, bmp)
                        statusMsg = "Captured image ready for photocopy."
                    }
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val file = viewModel.repository.storage.createTimestampedFile(
                viewModel.repository.storage.cameraDir,
                "photocopy_cam",
                "jpg"
            )
            pendingCameraFile = file
            cameraLauncher.launch(viewModel.repository.storage.getFileProviderUri(file))
        } else {
            statusMsg = "Camera permission is required to capture documents for photocopy."
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val local = viewModel.repository.storage.copyUriToLocalFile(uri, prefix = "photocopy_img", extension = "jpg")
                val bmp = BitmapFactory.decodeFile(local.absolutePath)
                if (bmp != null) {
                    withContext(Dispatchers.Main) {
                        assignBitmap(pendingCaptureTarget, bmp)
                        statusMsg = "Loaded photo into Photocopy Studio."
                    }
                }
            }
        }
    }

    fun launchCameraFor(target: CaptureTarget) {
        pendingCaptureTarget = target
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val file = viewModel.repository.storage.createTimestampedFile(
                viewModel.repository.storage.cameraDir,
                "photocopy_cam",
                "jpg"
            )
            pendingCameraFile = file
            cameraLauncher.launch(viewModel.repository.storage.getFileProviderUri(file))
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchGalleryFor(target: CaptureTarget) {
        pendingCaptureTarget = target
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Re-render realistic paper sheet preview whenever inputs or controls change
    LaunchedEffect(
        mode, singleBitmap, idFrontBitmap, idBackBitmap,
        filter, paperSize, darkness, contrast,
        singleRotation, frontRotation, backRotation, showCutGuides
    ) {
        previewSheet = withContext(Dispatchers.Default) {
            when (mode) {
                PhotocopyMode.SINGLE_PAGE -> {
                    val src = singleBitmap ?: return@withContext null
                    TemplateDocumentEngine.renderSinglePhotocopySheet(
                        source = src,
                        paperSize = paperSize,
                        filter = filter,
                        darkness = darkness,
                        contrast = contrast,
                        rotationDegrees = singleRotation,
                        dpi = 140
                    )
                }
                PhotocopyMode.ID_TWO_IN_ONE -> {
                    if (idFrontBitmap == null && idBackBitmap == null) return@withContext null
                    TemplateDocumentEngine.renderIdTwoInOneCopySheet(
                        front = idFrontBitmap,
                        back = idBackBitmap,
                        paperSize = paperSize,
                        filter = filter,
                        darkness = darkness,
                        contrast = contrast,
                        frontRotation = frontRotation,
                        backRotation = backRotation,
                        showCutGuides = showCutGuides,
                        dpi = 140
                    )
                }
            }
        }
    }

    fun exportAndProceed(openPrint: Boolean) {
        scope.launch {
            val hiRes = withContext(Dispatchers.Default) {
                when (mode) {
                    PhotocopyMode.SINGLE_PAGE -> {
                        val src = singleBitmap ?: return@withContext null
                        TemplateDocumentEngine.renderSinglePhotocopySheet(
                            source = src,
                            paperSize = paperSize,
                            filter = filter,
                            darkness = darkness,
                            contrast = contrast,
                            rotationDegrees = singleRotation,
                            dpi = 220
                        )
                    }
                    PhotocopyMode.ID_TWO_IN_ONE -> {
                        if (idFrontBitmap == null && idBackBitmap == null) return@withContext null
                        TemplateDocumentEngine.renderIdTwoInOneCopySheet(
                            front = idFrontBitmap,
                            back = idBackBitmap,
                            paperSize = paperSize,
                            filter = filter,
                            darkness = darkness,
                            contrast = contrast,
                            frontRotation = frontRotation,
                            backRotation = backRotation,
                            showCutGuides = showCutGuides,
                            dpi = 220
                        )
                    }
                }
            } ?: return@launch

            val pdfFile = withContext(Dispatchers.IO) {
                val out = viewModel.repository.storage.createTimestampedFile(
                    viewModel.repository.storage.projectsDir,
                    if (mode == PhotocopyMode.ID_TWO_IN_ONE) "id_photocopy_2in1" else "photocopy",
                    "pdf"
                )
                TemplateDocumentEngine.exportBitmapToSinglePagePdf(hiRes, paperSize, out)
            }
            hiRes.recycle()

            val title = if (mode == PhotocopyMode.ID_TWO_IN_ONE) "ID 2-in-1 Photocopy" else "Document Photocopy"
            viewModel.saveStudioProject(
                title = title,
                type = ProjectType.PHOTOCOPY,
                file = pdfFile,
                mimeType = "application/pdf",
                pageCount = 1,
                summary = "${paperSize.name} • ${filter.label} • $copies copy(s)"
            )

            if (openPrint) {
                val colorMode = when (filter) {
                    PhotocopyFilter.BW_XEROX -> ColorMode.BLACK_AND_WHITE
                    PhotocopyFilter.GRAYSCALE -> ColorMode.GRAYSCALE
                    PhotocopyFilter.COLOR_ENHANCED, PhotocopyFilter.ORIGINAL -> ColorMode.COLOR
                }
                viewModel.openPrintPreview(
                    file = pdfFile,
                    mimeType = "application/pdf",
                    documentName = title,
                    customSettings = PrintSettings(
                        paperSize = paperSize,
                        colorMode = colorMode,
                        copies = copies
                    )
                )
                onOpenPrintPreview()
            } else {
                statusMsg = "Saved photocopy PDF to Projects."
            }
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Photocopy Studio",
                subtitle = "Instant Xerox Copy • ID Front+Back 2-in-1 • Direct Print",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = onOpenHardwareScanner,
                        modifier = Modifier.testTag("photocopy_open_scanner_button")
                    ) {
                        Icon(Icons.Default.Scanner, contentDescription = "Scan from physical printer")
                    }
                }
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
            statusMsg?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            // Copier Mode Switcher
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PhotocopyMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(m.label) },
                        leadingIcon = {
                            Icon(
                                if (m == PhotocopyMode.SINGLE_PAGE) Icons.Default.Description else Icons.Default.CreditCard,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("photocopy_mode_${m.name.lowercase()}")
                    )
                }
            }

            // Capture / Import Controls
            if (mode == PhotocopyMode.SINGLE_PAGE) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { launchCameraFor(CaptureTarget.SINGLE) },
                        modifier = Modifier.weight(1f).testTag("photocopy_camera_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = { launchGalleryFor(CaptureTarget.SINGLE) },
                        modifier = Modifier.weight(1f).testTag("photocopy_gallery_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gallery")
                    }
                    OutlinedButton(
                        onClick = { singleRotation = (singleRotation + 90) % 360 },
                        enabled = singleBitmap != null,
                        modifier = Modifier.testTag("photocopy_rotate_button")
                    ) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate 90 degrees", modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                // ID 2-in-1 Front & Back Capture Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IdCaptureSlotCard(
                        title = "Front Side",
                        loaded = idFrontBitmap != null,
                        onCamera = { launchCameraFor(CaptureTarget.ID_FRONT) },
                        onGallery = { launchGalleryFor(CaptureTarget.ID_FRONT) },
                        onRotate = { frontRotation = (frontRotation + 90) % 360 },
                        modifier = Modifier.weight(1f)
                    )
                    IdCaptureSlotCard(
                        title = "Back Side",
                        loaded = idBackBitmap != null,
                        onCamera = { launchCameraFor(CaptureTarget.ID_BACK) },
                        onGallery = { launchGalleryFor(CaptureTarget.ID_BACK) },
                        onRotate = { backRotation = (backRotation + 90) % 360 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Realistic Paper Preview
            SectionHeader("Live Paper Preview", "${paperSize.name} • ${filter.label}")
            if (previewSheet == null) {
                EmptyStudioCard(
                    title = if (mode == PhotocopyMode.ID_TWO_IN_ONE) "ID 2-in-1 Photocopy Sheet" else "Instant Document Photocopy",
                    message = if (mode == PhotocopyMode.ID_TWO_IN_ONE) {
                        "Capture or pick both Front and Back of any ID card (Aadhaar, PAN, License, Student ID) to place both sides cleanly onto ONE A4 sheet."
                    } else {
                        "Snap a photo with Camera or pick an image from Gallery. Apply crisp B&W Xerox, Grayscale, or Color Copy filters and print directly."
                    },
                    icon = Icons.Default.ContentCopy
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shadowElevation = 6.dp,
                        shape = RoundedCornerShape(4.dp),
                        color = Color.White,
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(paperSize.aspectRatio)
                            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(4.dp))
                    ) {
                        Image(
                            bitmap = previewSheet!!.asImageBitmap(),
                            contentDescription = "Photocopy paper preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Copier Settings Panel
            SectionHeader("Copier Controls")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Copy Filter", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PhotocopyFilter.entries.forEach { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = { Text(f.label) },
                                modifier = Modifier.testTag("photocopy_filter_${f.name.lowercase()}")
                            )
                        }
                    }

                    Text("Paper Size", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(PaperSize.A4, PaperSize.A5, PaperSize.LETTER).forEach { sz ->
                            FilterChip(
                                selected = paperSize == sz,
                                onClick = { paperSize = sz },
                                label = { Text(sz.name) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Number of Copies", style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { if (copies > 1) copies-- },
                                modifier = Modifier.testTag("photocopy_copies_minus")
                            ) { Icon(Icons.Default.Remove, contentDescription = "Decrease copies") }
                            Text(
                                text = copies.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { if (copies < 20) copies++ },
                                modifier = Modifier.testTag("photocopy_copies_plus")
                            ) { Icon(Icons.Default.Add, contentDescription = "Increase copies") }
                        }
                    }

                    Text("Ink Darkness (${darkness.toInt()})", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = darkness,
                        onValueChange = { darkness = it },
                        valueRange = -45f..45f
                    )

                    Text("Contrast (${String.format("%.2f", contrast)}×)", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = contrast,
                        onValueChange = { contrast = it },
                        valueRange = 0.7f..1.6f
                    )

                    if (mode == PhotocopyMode.ID_TWO_IN_ONE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Show Dashed Cut Guides", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = showCutGuides, onCheckedChange = { showCutGuides = it })
                        }
                    }
                }
            }

            // Primary Actions
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { exportAndProceed(openPrint = false) },
                    enabled = previewSheet != null,
                    modifier = Modifier.weight(1f).testTag("photocopy_save_pdf_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save PDF")
                }
                Button(
                    onClick = { exportAndProceed(openPrint = true) },
                    enabled = previewSheet != null,
                    modifier = Modifier.weight(1.3f).testTag("photocopy_print_now_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Print $copies Copy${if (copies > 1) "s" else ""}")
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun IdCaptureSlotCard(
    title: String,
    loaded: Boolean,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.border(
            1.dp,
            if (loaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            RoundedCornerShape(14.dp)
        )
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (loaded) {
                    IconButton(onClick = onRotate, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate $title", modifier = Modifier.size(16.dp))
                    }
                }
            }
            Text(
                text = if (loaded) "Ready" else "Not captured",
                style = MaterialTheme.typography.labelSmall,
                color = if (loaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = onCamera, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Capture $title", modifier = Modifier.size(16.dp))
                }
                OutlinedButton(onClick = onGallery, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Pick $title", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
