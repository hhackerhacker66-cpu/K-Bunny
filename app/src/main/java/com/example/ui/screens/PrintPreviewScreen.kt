package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.PrintJobEntity
import com.example.data.model.ColorMode
import com.example.data.model.DuplexMode
import com.example.data.model.MarginPreset
import com.example.data.model.PageOrientation
import com.example.data.model.PaperSize
import com.example.data.model.PhotoAlignment
import com.example.data.model.PrintJobStatus
import com.example.data.model.PrintQuality
import com.example.data.model.PrintSettings
import com.example.data.model.ScaleMode
import com.example.engine.raster.RasterEncoders
import com.example.studio.PdfToolkit
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrintPreviewScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrinterSettings: () -> Unit
) {
    val payload by viewModel.pendingPrint.collectAsStateWithLifecycle()
    val availablePrinters by viewModel.allAvailablePrinters.collectAsStateWithLifecycle()
    val selectedPrinterState by viewModel.selectedPrinter.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()
    val savedPresets by viewModel.savedPresets.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    val printerChoices = remember(availablePrinters) {
        availablePrinters + viewModel.androidFrameworkPrinter
    }
    var chosenPrinter by remember(selectedPrinterState, printerChoices, prefs.lastUsedPrinterId) {
        val lastUsed = printerChoices.firstOrNull { it.id == prefs.lastUsedPrinterId }
        mutableStateOf(selectedPrinterState ?: lastUsed ?: printerChoices.first())
    }

    var settings by remember(payload) {
        mutableStateOf(payload?.initialSettings ?: PrintSettings())
    }
    var customWText by remember { mutableStateOf("210") }
    var customHText by remember { mutableStateOf("297") }
    var totalSourcePages by remember { mutableIntStateOf(1) }
    var currentPageIdx by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewZoom by remember { mutableFloatStateOf(1f) }
    var recommendedPaper by remember { mutableStateOf<PaperSize?>(null) }
    var duplicateJob by remember { mutableStateOf<PrintJobEntity?>(null) }
    var scheduleMinutes by remember { mutableIntStateOf(0) }
    var newPresetName by remember { mutableStateOf("") }
    var showSavePresetRow by remember { mutableStateOf(false) }
    var dispatchFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val activePayload = payload
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    LaunchedEffect(activePayload) {
        val p = activePayload ?: return@LaunchedEffect
        val isPdf = p.mimeType.contains("pdf", ignoreCase = true) || p.file.extension.equals("pdf", ignoreCase = true)
        totalSourcePages = if (isPdf) PdfToolkit.getPageCount(p.file).coerceAtLeast(1) else 1
        currentPageIdx = 0
        recommendedPaper = withContext(Dispatchers.IO) {
            if (isPdf) {
                PaperSize.A4
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(p.file.absolutePath, opts)
                RasterEncoders.recommendPaperSize(opts.outWidth, opts.outHeight, isPhoto = true)
            }
        }
    }

    LaunchedEffect(activePayload, settings) {
        val p = activePayload ?: return@LaunchedEffect
        duplicateJob = viewModel.findDuplicatePrint(p.file, settings)
    }

    LaunchedEffect(activePayload, currentPageIdx, settings) {
        val p = activePayload ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.Default) {
            val raw = if (p.mimeType.contains("pdf", ignoreCase = true) || p.file.extension.equals("pdf", ignoreCase = true)) {
                PdfToolkit.renderPdfPageBitmap(p.file, currentPageIdx, 900)
            } else {
                BitmapFactory.decodeFile(p.file.absolutePath)
            } ?: return@withContext null

            val (w, h) = RasterEncoders.computePaperPixelSize(settings, dpi = 120)
            RasterEncoders.layoutBitmapOnPrintSheet(raw, settings, w, h).also { raw.recycle() }
        }
    }

    val selectedPagesCount = remember(settings.pageRange, totalSourcePages) {
        RasterEncoders.parsePageRange(settings.pageRange, totalSourcePages).size
    }
    val estimatedSheets = remember(selectedPagesCount, settings.copies, settings.duplexMode) {
        val perCopy = if (settings.duplexMode != DuplexMode.SINGLE_SIDED) {
            (selectedPagesCount + 1) / 2
        } else {
            selectedPagesCount
        }
        perCopy * settings.copies
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Advanced Print Preview",
                subtitle = activePayload?.documentName ?: "No document loaded",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { showSavePresetRow = !showSavePresetRow },
                        modifier = Modifier.testTag("preview_save_preset_toggle")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "Save print preset")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (activePayload == null) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding).padding(20.dp), contentAlignment = Alignment.Center) {
                EmptyStudioCard(
                    title = "No Document Selected",
                    message = "Choose a photo, PDF, passport sheet, ID card, or scan to preview and print directly.",
                    actionLabel = "Go Back",
                    onAction = onBack
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Real Printer Low-Paper / Low-Ink Alerts
            if (chosenPrinter.capabilities.lowPaperWarning || chosenPrinter.capabilities.lowInkWarning) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = StudioAmber.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, StudioAmber, MaterialTheme.shapes.medium)
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = StudioAmber)
                        Text(
                            text = buildString {
                                append("${chosenPrinter.name} reported: ")
                                if (chosenPrinter.capabilities.lowPaperWarning) append("Low/Empty Paper ")
                                if (chosenPrinter.capabilities.lowInkWarning) append("Low Ink/Toner ")
                            }.trim(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Duplicate Print Detection Banner
            duplicateJob?.let { dup ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = StudioAmber.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, StudioAmber, MaterialTheme.shapes.medium).testTag("duplicate_print_warning")
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = StudioAmber, modifier = Modifier.size(18.dp))
                        Text(
                            "Duplicate Print Detected: '${dup.documentName}' was already printed on ${dup.printerName} (${dateFmt.format(Date(dup.timestamp))}).",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Save Preset Inline Bar
            if (showSavePresetRow) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newPresetName,
                        onValueChange = { newPresetName = it },
                        label = { Text("Preset Name (e.g. 4×6 Photo Best)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("preset_name_input")
                    )
                    Button(
                        enabled = newPresetName.isNotBlank(),
                        onClick = {
                            viewModel.savePrintPreset(newPresetName, settings)
                            newPresetName = ""
                            showSavePresetRow = false
                        },
                        modifier = Modifier.testTag("preset_save_confirm_button")
                    ) { Text("Save") }
                }
            }

            // Live Paper Preview Canvas
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(275.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    previewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Live print sheet preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(scaleX = previewZoom, scaleY = previewZoom)
                        )
                    }
                }
            }

            // Zoom, Rotate, Crop, Page Nav Toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { previewZoom = (previewZoom - 0.25f).coerceAtLeast(1f) }) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                    }
                    Text("${(previewZoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    IconButton(onClick = { previewZoom = (previewZoom + 0.25f).coerceAtMost(2.5f) }) {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                    }
                    IconButton(
                        onClick = { settings = settings.copy(rotationDegrees = (settings.rotationDegrees + 90) % 360) },
                        modifier = Modifier.testTag("preview_rotate_button")
                    ) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate page")
                    }
                    IconButton(
                        onClick = {
                            val nextScale = if (settings.scaleMode == ScaleMode.FILL_PAGE) ScaleMode.FIT_TO_PAGE else ScaleMode.FILL_PAGE
                            settings = settings.copy(scaleMode = nextScale)
                        }
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = "Toggle crop fill")
                    }
                }

                if (totalSourcePages > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(enabled = currentPageIdx > 0, onClick = { currentPageIdx-- }) { Text("‹") }
                        Text(" ${currentPageIdx + 1}/$totalSourcePages ", style = MaterialTheme.typography.labelMedium)
                        OutlinedButton(enabled = currentPageIdx + 1 < totalSourcePages, onClick = { currentPageIdx++ }) { Text("›") }
                    }
                }
            }

            // Smart Paper Recommendation + Saved Presets Strip
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                recommendedPaper?.let { rec ->
                    FilterChip(
                        selected = settings.paperSize == rec,
                        onClick = { settings = settings.copy(paperSize = rec) },
                        label = { Text("Recommended: ${rec.name}") },
                        leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
                savedPresets.forEach { preset ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            settings = settings.copy(
                                paperSize = runCatching { PaperSize.valueOf(preset.paperSize) }.getOrDefault(settings.paperSize),
                                orientation = runCatching { PageOrientation.valueOf(preset.orientation) }.getOrDefault(settings.orientation),
                                colorMode = runCatching { ColorMode.valueOf(preset.colorMode) }.getOrDefault(settings.colorMode),
                                quality = runCatching { PrintQuality.valueOf(preset.quality) }.getOrDefault(settings.quality),
                                margins = runCatching { MarginPreset.valueOf(preset.margins) }.getOrDefault(settings.margins),
                                borderless = preset.borderless,
                                duplexMode = runCatching { DuplexMode.valueOf(preset.duplexMode) }.getOrDefault(settings.duplexMode),
                                scaleMode = runCatching { ScaleMode.valueOf(preset.scaleMode) }.getOrDefault(settings.scaleMode),
                                photosPerSheet = preset.photosPerSheet,
                                copies = preset.copies
                            )
                        },
                        label = { Text("Preset: ${preset.name}") }
                    )
                }
            }

            // Target Printer Selector
            SectionHeader("Select Printer", "${printerChoices.size} targets")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                printerChoices.forEach { printer ->
                    FilterChip(
                        selected = chosenPrinter.id == printer.id,
                        onClick = {
                            chosenPrinter = printer
                            viewModel.selectPrinter(printer)
                            printer.capabilities.detectedPaperSize()?.let { detected ->
                                settings = settings.copy(paperSize = detected)
                            }
                        },
                        label = { Text("${printer.name} (${printer.transport.label.substringBefore(" ")})") }
                    )
                }
                OutlinedButton(onClick = onOpenPrinterSettings) { Text("+ Add Printer") }
            }

            if (!chosenPrinter.isCompatible) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = StudioCrimson.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, StudioCrimson, MaterialTheme.shapes.medium)
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = StudioCrimson)
                        Text(
                            text = chosenPrinter.incompatibilityReason.ifBlank { "Selected printer protocol is unsupported." },
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioCrimson
                        )
                    }
                }
            }

            // Full Professional Print Settings Card
            SectionHeader("Professional Print Settings")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Paper Size", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PaperSize.entries.forEach { sz ->
                            FilterChip(
                                selected = settings.paperSize == sz,
                                onClick = { settings = settings.copy(paperSize = sz) },
                                label = { Text(sz.label) }
                            )
                        }
                    }

                    if (settings.paperSize == PaperSize.CUSTOM) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customWText,
                                onValueChange = {
                                    customWText = it
                                    it.toFloatOrNull()?.let { w -> settings = settings.copy(customWidthMm = w) }
                                },
                                label = { Text("Width (mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = customHText,
                                onValueChange = {
                                    customHText = it
                                    it.toFloatOrNull()?.let { h -> settings = settings.copy(customHeightMm = h) }
                                },
                                label = { Text("Height (mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text("Orientation & Colour", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PageOrientation.entries.forEach { o ->
                            FilterChip(
                                selected = settings.orientation == o,
                                onClick = { settings = settings.copy(orientation = o) },
                                label = { Text(o.label) }
                            )
                        }
                        ColorMode.entries.forEach { c ->
                            FilterChip(
                                selected = settings.colorMode == c,
                                onClick = { settings = settings.copy(colorMode = c) },
                                label = { Text(c.label) }
                            )
                        }
                    }

                    Text("Quality & Duplex", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PrintQuality.entries.forEach { q ->
                            FilterChip(
                                selected = settings.quality == q,
                                onClick = { settings = settings.copy(quality = q) },
                                label = { Text(q.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        DuplexMode.entries.forEach { d ->
                            FilterChip(
                                selected = settings.duplexMode == d,
                                onClick = { settings = settings.copy(duplexMode = d) },
                                label = { Text(d.label) },
                                modifier = Modifier.testTag("preview_duplex_${d.name.lowercase()}")
                            )
                        }
                    }

                    // Borderless toggle
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column {
                            Text("Borderless Printing", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (chosenPrinter.capabilities.supportsBorderless) "Supported by printer" else "Zero-margin edge-to-edge layout",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.borderless,
                            onCheckedChange = { settings = settings.copy(borderless = it) },
                            modifier = Modifier.testTag("preview_borderless_switch")
                        )
                    }

                    if (!settings.borderless) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            MarginPreset.entries.forEach { m ->
                                FilterChip(
                                    selected = settings.margins == m,
                                    onClick = { settings = settings.copy(margins = m) },
                                    label = { Text(m.label) }
                                )
                            }
                        }
                    }

                    // N-Up Multiple Photos Per Sheet & Positioning
                    Text("Photos Per Sheet (N-Up) & Positioning", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 4, 6).forEach { count ->
                            FilterChip(
                                selected = settings.photosPerSheet == count,
                                onClick = { settings = settings.copy(photosPerSheet = count) },
                                label = { Text("${count}/sheet") },
                                modifier = Modifier.testTag("preview_nup_$count")
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ScaleMode.entries.forEach { sc ->
                            FilterChip(
                                selected = settings.scaleMode == sc,
                                onClick = { settings = settings.copy(scaleMode = sc) },
                                label = { Text(sc.label) }
                            )
                        }
                        PhotoAlignment.entries.forEach { align ->
                            FilterChip(
                                selected = settings.photoAlignment == align,
                                onClick = { settings = settings.copy(photoAlignment = align) },
                                label = { Text(align.label) }
                            )
                        }
                    }

                    // Copies & Page Range
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Copies", style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { settings = settings.copy(copies = (settings.copies - 1).coerceAtLeast(1)) },
                                modifier = Modifier.testTag("preview_copies_minus")
                            ) { Icon(Icons.Default.Remove, contentDescription = "Decrease copies") }
                            Text("${settings.copies}", style = MaterialTheme.typography.titleMedium)
                            IconButton(
                                onClick = { settings = settings.copy(copies = (settings.copies + 1).coerceAtMost(99)) },
                                modifier = Modifier.testTag("preview_copies_plus")
                            ) { Icon(Icons.Default.Add, contentDescription = "Increase copies") }
                        }
                    }

                    if (totalSourcePages > 1) {
                        OutlinedTextField(
                            value = settings.pageRange,
                            onValueChange = { settings = settings.copy(pageRange = it) },
                            label = { Text("Page Arrangement / Range (e.g. All, 1-2, 4, 3)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Print Job Scheduling
                    Text("Print Schedule", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(0 to "Print Now", 5 to "In 5 min", 15 to "In 15 min", 30 to "In 30 min", 60 to "In 1 hr").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = scheduleMinutes == mins,
                                onClick = { scheduleMinutes = mins },
                                label = { Text(lbl) },
                                leadingIcon = if (mins > 0) {
                                    { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                } else null
                            )
                        }
                    }
                }
            }

            // Output Summary & Confirm Print Button
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Estimated Output: $estimatedSheets sheet(s) • ${settings.duplexMode.label} • ${settings.photosPerSheet}/sheet",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "${chosenPrinter.name} • ${chosenPrinter.protocol.label} • ${settings.paperSize.name} • ${settings.colorMode.label} • ${settings.quality.dpi} DPI",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    dispatchFeedback = null
                    viewModel.startDirectPrint(activePayload, chosenPrinter, settings, scheduleMinutes) { ok, msg ->
                        dispatchFeedback = ok to msg
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("confirm_direct_print_button")
            ) {
                Icon(if (scheduleMinutes > 0) Icons.Default.Schedule else Icons.Default.Print, contentDescription = "Confirm print")
                Spacer(Modifier.width(8.dp))
                Text(if (scheduleMinutes > 0) "Schedule Direct Print (+$scheduleMinutes min)" else "Confirm & Send Direct Print Job")
            }

            dispatchFeedback?.let { (ok, msg) ->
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

            // Live Print Queue with Pause / Resume / Cancel
            if (activeQueue.isNotEmpty()) {
                SectionHeader("Active Print Queue", "${activeQueue.size}")
                activeQueue.forEach { job ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(job.documentName, style = MaterialTheme.typography.titleSmall)
                                    Text("${job.printerName} • ${job.status.label}", style = MaterialTheme.typography.labelSmall)
                                }
                                Row {
                                    if (job.status == PrintJobStatus.PAUSED) {
                                        IconButton(onClick = { viewModel.printEngine.resumeJob(job.localId) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume print job", tint = StudioEmerald)
                                        }
                                    } else if (job.status in listOf(
                                            PrintJobStatus.SCHEDULED,
                                            PrintJobStatus.QUEUED,
                                            PrintJobStatus.PREPARING,
                                            PrintJobStatus.PRINTING,
                                            PrintJobStatus.RETRYING
                                        )
                                    ) {
                                        IconButton(onClick = { viewModel.printEngine.pauseJob(job.localId) }) {
                                            Icon(Icons.Default.Pause, contentDescription = "Pause print job", tint = StudioAmber)
                                        }
                                    }
                                    if (job.status !in listOf(PrintJobStatus.COMPLETED, PrintJobStatus.FAILED, PrintJobStatus.CANCELLED)) {
                                        IconButton(onClick = { viewModel.printEngine.cancelJob(job.localId) }) {
                                            Icon(Icons.Default.Cancel, contentDescription = "Cancel print job", tint = StudioCrimson)
                                        }
                                    }
                                }
                            }
                            if (job.status == PrintJobStatus.PRINTING || job.status == PrintJobStatus.RASTERIZING) {
                                LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth())
                            }
                            Text(job.statusDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
