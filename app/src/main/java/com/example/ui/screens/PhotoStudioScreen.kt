package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ProjectType
import com.example.studio.ImageStudioEngine
import com.example.studio.PhotoEditConfig
import com.example.studio.StandardPhotoSizes
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PhotoStudioScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var config by remember { mutableStateOf(PhotoEditConfig()) }
    var selectedSizeId by remember { mutableStateOf("original") }
    var customWidthCm by remember { mutableStateOf("10") }
    var customHeightCm by remember { mutableStateOf("15") }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun loadUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
            withContext(Dispatchers.Main) {
                if (bmp != null) {
                    sourceBitmap = bmp
                    config = PhotoEditConfig()
                    statusMsg = "Photo loaded (${bmp.width}×${bmp.height} px)"
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) loadUri(uri)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingCameraFile
        if (success && file != null && file.exists()) {
            scope.launch(Dispatchers.IO) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                withContext(Dispatchers.Main) {
                    if (bmp != null) {
                        sourceBitmap = bmp
                        config = PhotoEditConfig()
                        statusMsg = "Camera photo captured"
                    }
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = viewModel.repository.storage.createTimestampedFile(viewModel.repository.storage.cameraDir, "cam", "jpg")
            pendingCameraFile = f
            takePictureLauncher.launch(viewModel.repository.storage.getFileProviderUri(f))
        } else {
            statusMsg = "Camera permission denied."
        }
    }

    LaunchedEffect(sourceBitmap, config) {
        val src = sourceBitmap ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            ImageStudioEngine.applyPhotoEdits(src, config, maxOutputDim = 1000)
        }
        previewBitmap = rendered
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Photo Studio",
                subtitle = "Crop • Enhance • Backdrop • Resize • Direct Print",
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
            // Source selector buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("photo_studio_pick_gallery")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Pick photo")
                    Spacer(Modifier.width(8.dp))
                    Text("Gallery")
                }
                OutlinedButton(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            val f = viewModel.repository.storage.createTimestampedFile(
                                viewModel.repository.storage.cameraDir, "cam", "jpg"
                            )
                            pendingCameraFile = f
                            takePictureLauncher.launch(viewModel.repository.storage.getFileProviderUri(f))
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("photo_studio_camera")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Take photo")
                    Spacer(Modifier.width(8.dp))
                    Text("Camera")
                }
            }

            if (previewBitmap == null) {
                EmptyStudioCard(
                    title = "Select or Capture a Photo",
                    message = "Edit brightness, contrast, saturation, crop, rotate, switch background to white/custom color, add borders, resize to print dimensions, and print directly.",
                    icon = Icons.Default.PhotoLibrary
                )
            } else {
                // Live Preview Box
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Image(
                            bitmap = previewBitmap!!.asImageBitmap(),
                            contentDescription = "Edited photo preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                statusMsg?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                // Quick Transform & Auto-Enhance Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { config = config.copy(rotationDegrees = (config.rotationDegrees + 90) % 360) },
                        modifier = Modifier.weight(1f).testTag("photo_rotate_button")
                    ) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate 90 degrees")
                        Spacer(Modifier.width(6.dp))
                        Text("Rotate 90°")
                    }
                    FilterChip(
                        selected = config.autoEnhance,
                        onClick = { config = config.copy(autoEnhance = !config.autoEnhance) },
                        label = { Text("Auto Enhance") },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("photo_auto_enhance_chip")
                    )
                }

                // Print Photo Size Presets
                SectionHeader("Photo Print Size", selectedSizeId.uppercase())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StandardPhotoSizes.forEach { preset ->
                        FilterChip(
                            selected = selectedSizeId == preset.id,
                            onClick = {
                                selectedSizeId = preset.id
                                if (preset.id == "custom") {
                                    config = config.copy(
                                        targetWidthCm = customWidthCm.toFloatOrNull() ?: 10f,
                                        targetHeightCm = customHeightCm.toFloatOrNull() ?: 15f
                                    )
                                } else {
                                    config = config.copy(
                                        targetWidthCm = preset.widthCm,
                                        targetHeightCm = preset.heightCm
                                    )
                                }
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }

                if (selectedSizeId == "custom") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = customWidthCm,
                            onValueChange = {
                                customWidthCm = it
                                config = config.copy(targetWidthCm = it.toFloatOrNull())
                            },
                            label = { Text("Width (cm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customHeightCm,
                            onValueChange = {
                                customHeightCm = it
                                config = config.copy(targetHeightCm = it.toFloatOrNull())
                            },
                            label = { Text("Height (cm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Crop Trim Sliders
                SectionHeader("Crop & Color Adjustments")
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Horizontal Crop Margin: ${(config.cropLeft * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.cropLeft,
                            onValueChange = { v -> config = config.copy(cropLeft = v, cropRight = (1f - v).coerceAtLeast(v + 0.2f)) },
                            valueRange = 0f..0.35f
                        )
                        Text("Vertical Crop Margin: ${(config.cropTop * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.cropTop,
                            onValueChange = { v -> config = config.copy(cropTop = v, cropBottom = (1f - v).coerceAtLeast(v + 0.2f)) },
                            valueRange = 0f..0.35f
                        )
                        Text("Brightness: ${config.brightness.toInt()}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.brightness,
                            onValueChange = { config = config.copy(brightness = it) },
                            valueRange = -80f..80f
                        )
                        Text("Contrast: ${String.format("%.2f", config.contrast)}x", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.contrast,
                            onValueChange = { config = config.copy(contrast = it) },
                            valueRange = 0.5f..1.8f
                        )
                        Text("Saturation: ${String.format("%.2f", config.saturation)}x", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.saturation,
                            onValueChange = { config = config.copy(saturation = it) },
                            valueRange = 0f..2.0f
                        )
                    }
                }

                // Background & Photo Border Controls
                SectionHeader("Background & Border")
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Replace Backdrop", style = MaterialTheme.typography.titleSmall)
                                Text("Replace outer backdrop with white or custom color", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = config.replaceBackground,
                                onCheckedChange = { config = config.copy(replaceBackground = it) },
                                modifier = Modifier.testTag("photo_bg_replace_switch")
                            )
                        }

                        if (config.replaceBackground) {
                            val bgColors = listOf(
                                AndroidColor.WHITE,
                                AndroidColor.parseColor("#DBEAFE"),
                                AndroidColor.parseColor("#E2E8F0"),
                                AndroidColor.parseColor("#FEF3C7"),
                                AndroidColor.parseColor("#0891B2")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                bgColors.forEach { argb ->
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                width = if (config.backgroundColor == argb) 3.dp else 1.dp,
                                                color = if (config.backgroundColor == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                                shape = CircleShape
                                            )
                                            .clickable { config = config.copy(backgroundColor = argb) }
                                    )
                                }
                            }
                            Text("Backdrop Tolerance: ${config.bgTolerance}", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = config.bgTolerance.toFloat(),
                                onValueChange = { config = config.copy(bgTolerance = it.toInt()) },
                                valueRange = 15f..95f
                            )
                        }

                        Text("Photo Border Width: ${config.borderWidthPx} px", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = config.borderWidthPx.toFloat(),
                            onValueChange = { config = config.copy(borderWidthPx = it.toInt()) },
                            valueRange = 0f..64f
                        )
                    }
                }

                // Save & Direct Print Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val src = sourceBitmap ?: return@OutlinedButton
                            scope.launch {
                                val full = withContext(Dispatchers.Default) {
                                    ImageStudioEngine.applyPhotoEdits(src, config, maxOutputDim = 2200)
                                }
                                val file = viewModel.repository.storage.saveBitmapAsJpeg(full, prefix = "photo_studio")
                                full.recycle()
                                viewModel.saveStudioProject(
                                    title = "Edited Photo (${selectedSizeId.uppercase()})",
                                    type = ProjectType.PHOTO,
                                    file = file,
                                    mimeType = "image/jpeg",
                                    summary = "Size: $selectedSizeId • Rot: ${config.rotationDegrees}°"
                                )
                                statusMsg = "Saved locally to Projects (${file.name})"
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("photo_save_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save edited photo")
                        Spacer(Modifier.width(6.dp))
                        Text("Save Photo")
                    }
                    Button(
                        onClick = {
                            val src = sourceBitmap ?: return@Button
                            scope.launch {
                                val full = withContext(Dispatchers.Default) {
                                    ImageStudioEngine.applyPhotoEdits(src, config, maxOutputDim = 2200)
                                }
                                val file = viewModel.repository.storage.saveBitmapAsJpeg(
                                    full,
                                    dir = viewModel.repository.storage.spoolDir,
                                    prefix = "print_photo"
                                )
                                full.recycle()
                                viewModel.openPrintPreview(file, "image/jpeg", "Photo_${selectedSizeId}")
                                onOpenPrintPreview()
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("photo_direct_print_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = "Print photo directly")
                        Spacer(Modifier.width(6.dp))
                        Text("Print Now")
                    }
                }
            }
        }
    }
}
