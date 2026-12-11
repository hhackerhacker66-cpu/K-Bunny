package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperSize
import com.example.data.model.ProjectType
import com.example.studio.ImageStudioEngine
import com.example.studio.PdfToolkit
import com.example.studio.StandardPassportTemplates
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PassportStudioScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sheetPreview by remember { mutableStateOf<Bitmap?>(null) }
    var selectedTemplate by remember { mutableStateOf(StandardPassportTemplates.first()) }
    var customWmm by remember { mutableStateOf("35") }
    var customHmm by remember { mutableStateOf("45") }
    var sheetPaper by remember { mutableStateOf(PaperSize.PHOTO_4X6) }
    var photoCount by remember { mutableIntStateOf(8) }
    var zoom by remember { mutableFloatStateOf(1.1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var replaceBg by remember { mutableStateOf(false) }
    var bgColor by remember { mutableIntStateOf(AndroidColor.WHITE) }
    var showFaceGuide by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val activeWidthMm = if (selectedTemplate.id == "custom") customWmm.toFloatOrNull() ?: 35f else selectedTemplate.widthMm
    val activeHeightMm = if (selectedTemplate.id == "custom") customHmm.toFloatOrNull() ?: 45f else selectedTemplate.heightMm

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                withContext(Dispatchers.Main) {
                    if (bmp != null) sourceBitmap = bmp
                }
            }
        }
    }

    LaunchedEffect(
        sourceBitmap, activeWidthMm, activeHeightMm, sheetPaper, photoCount, zoom, offsetX, offsetY, replaceBg, bgColor
    ) {
        val src = sourceBitmap ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            ImageStudioEngine.composePassportSheet(
                source = src,
                photoWidthMm = activeWidthMm,
                photoHeightMm = activeHeightMm,
                sheetPaper = sheetPaper,
                photoCount = photoCount,
                zoom = zoom,
                offsetXFraction = offsetX,
                offsetYFraction = offsetY,
                replaceBackground = replaceBg,
                backgroundColor = bgColor,
                dpi = 140
            )
        }
        sheetPreview = rendered
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Passport Photo Studio",
                subtitle = "Face Guide • Auto Spacing • A4 & 4×6 Print Sheet",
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
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth().testTag("passport_select_photo_button")
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = "Select portrait photo")
                Spacer(Modifier.width(8.dp))
                Text(if (sourceBitmap == null) "Select Portrait Photo" else "Change Portrait Photo")
            }

            if (sourceBitmap == null) {
                EmptyStudioCard(
                    title = "Professional Passport Sheet Creator",
                    message = "Select a portrait photo to align with the ICAO face positioning oval, switch to a clean white background, arrange up to 32 copies on A4 or 4×6 paper, and print directly.",
                    icon = Icons.Default.AccountBox
                )
            } else {
                // Dual Preview: Face Guide Alignment + Printable Multi-Photo Sheet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Face Positioning Guide Card
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Color(bgColor),
                        modifier = Modifier
                            .weight(0.44f)
                            .aspectRatio((activeWidthMm / activeHeightMm).coerceIn(0.6f, 1.2f))
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                bitmap = sourceBitmap!!.asImageBitmap(),
                                contentDescription = "Passport face alignment preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (showFaceGuide) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                    val guideColor = Color(0xFF06B6D4)
                                    // Head oval
                                    val ovalW = size.width * 0.56f
                                    val ovalH = size.height * 0.52f
                                    drawOval(
                                        color = guideColor,
                                        topLeft = Offset((size.width - ovalW) / 2f, size.height * 0.14f),
                                        size = Size(ovalW, ovalH),
                                        style = Stroke(width = 3f, pathEffect = dash)
                                    )
                                    // Eye level line
                                    val eyeY = size.height * 0.38f
                                    drawLine(guideColor, Offset(0f, eyeY), Offset(size.width, eyeY), strokeWidth = 2f, pathEffect = dash)
                                    // Center vertical axis
                                    drawLine(guideColor.copy(alpha = 0.7f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2f, pathEffect = dash)
                                }
                            }
                        }
                    }

                    // Live Sheet Layout Preview
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(0.56f)
                            .height(210.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            sheetPreview?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Passport print sheet layout preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                statusText?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                // Templates
                SectionHeader("Passport Template", "${activeWidthMm.toInt()}×${activeHeightMm.toInt()} mm")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StandardPassportTemplates.forEach { tpl ->
                        FilterChip(
                            selected = selectedTemplate.id == tpl.id,
                            onClick = { selectedTemplate = tpl },
                            label = { Text(tpl.label) }
                        )
                    }
                }

                if (selectedTemplate.id == "custom") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = customWmm,
                            onValueChange = { customWmm = it },
                            label = { Text("Width (mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customHmm,
                            onValueChange = { customHmm = it },
                            label = { Text("Height (mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Paper & Count Selection
                SectionHeader("Sheet Paper & Count", "$photoCount photos")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(PaperSize.PHOTO_4X6, PaperSize.A4).forEach { paper ->
                        FilterChip(
                            selected = sheetPaper == paper,
                            onClick = {
                                sheetPaper = paper
                                if (paper == PaperSize.PHOTO_4X6 && photoCount > 8) photoCount = 8
                            },
                            label = { Text(paper.label) },
                            modifier = Modifier.testTag("passport_paper_${paper.name.lowercase()}")
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val maxForPaper = if (sheetPaper == PaperSize.A4) 32 else 12
                        Text("Photos on Sheet: $photoCount", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = photoCount.toFloat().coerceAtMost(maxForPaper.toFloat()),
                            onValueChange = { photoCount = it.toInt().coerceIn(1, maxForPaper) },
                            valueRange = 1f..maxForPaper.toFloat()
                        )
                        Text("Zoom: ${String.format("%.2f", zoom)}x", style = MaterialTheme.typography.bodySmall)
                        Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 0.8f..2.6f)
                        Text("Horizontal Position", style = MaterialTheme.typography.bodySmall)
                        Slider(value = offsetX, onValueChange = { offsetX = it }, valueRange = -0.6f..0.6f)
                        Text("Vertical Position", style = MaterialTheme.typography.bodySmall)
                        Slider(value = offsetY, onValueChange = { offsetY = it }, valueRange = -0.6f..0.6f)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Face Positioning Guide Overlay", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = showFaceGuide, onCheckedChange = { showFaceGuide = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Clean Background Fill", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = replaceBg, onCheckedChange = { replaceBg = it })
                        }
                        if (replaceBg) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(
                                    AndroidColor.WHITE,
                                    AndroidColor.parseColor("#E0F2FE"),
                                    AndroidColor.parseColor("#EFF6FF"),
                                    AndroidColor.parseColor("#F1F5F9")
                                ).forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Color(c))
                                            .border(
                                                if (bgColor == c) 3.dp else 1.dp,
                                                if (bgColor == c) MaterialTheme.colorScheme.primary else Color.Gray,
                                                CircleShape
                                            )
                                            .clickable { bgColor = c }
                                    )
                                }
                            }
                        }
                    }
                }

                // Export PDF & Print Sheet Buttons
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            val src = sourceBitmap ?: return@OutlinedButton
                            scope.launch {
                                val hiRes = withContext(Dispatchers.Default) {
                                    ImageStudioEngine.composePassportSheet(
                                        src, activeWidthMm, activeHeightMm, sheetPaper, photoCount,
                                        zoom, offsetX, offsetY, replaceBg, bgColor, dpi = 300
                                    )
                                }
                                val pdfFile = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.projectsDir, "passport_sheet", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(listOf(hiRes), sheetPaper, pdfFile)
                                hiRes.recycle()
                                viewModel.saveStudioProject(
                                    title = "Passport Sheet ($photoCount× ${selectedTemplate.id})",
                                    type = ProjectType.PASSPORT,
                                    file = pdfFile,
                                    mimeType = "application/pdf",
                                    summary = "${sheetPaper.label} • $photoCount copies"
                                )
                                statusText = "Saved print-ready PDF: ${pdfFile.name}"
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("passport_export_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Save passport PDF")
                        Spacer(Modifier.width(6.dp))
                        Text("Save PDF")
                    }
                    Button(
                        onClick = {
                            val src = sourceBitmap ?: return@Button
                            scope.launch {
                                val hiRes = withContext(Dispatchers.Default) {
                                    ImageStudioEngine.composePassportSheet(
                                        src, activeWidthMm, activeHeightMm, sheetPaper, photoCount,
                                        zoom, offsetX, offsetY, replaceBg, bgColor, dpi = 300
                                    )
                                }
                                val pdfFile = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.spoolDir, "passport_print", "pdf"
                                )
                                PdfToolkit.bitmapsToPdf(listOf(hiRes), sheetPaper, pdfFile)
                                hiRes.recycle()
                                viewModel.openPrintPreview(pdfFile, "application/pdf", "Passport_Sheet_${photoCount}x")
                                onOpenPrintPreview()
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("passport_print_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = "Print passport sheet")
                        Spacer(Modifier.width(6.dp))
                        Text("Print Sheet")
                    }
                }
            }
        }
    }
}
