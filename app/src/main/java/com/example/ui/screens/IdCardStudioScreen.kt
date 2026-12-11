package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import com.example.data.model.ProjectType
import com.example.studio.IdCardData
import com.example.studio.IdCardRenderer
import com.example.studio.IdCardTemplate
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun IdCardStudioScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var cardData by remember { mutableStateOf(IdCardData()) }
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var logoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var frontPreview by remember { mutableStateOf<Bitmap?>(null) }
    var backPreview by remember { mutableStateOf<Bitmap?>(null) }
    var previewTab by remember { mutableIntStateOf(0) } // 0 = Front, 1 = Back, 2 = Both
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                withContext(Dispatchers.Main) { photoBitmap = bmp }
            }
        }
    }

    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                withContext(Dispatchers.Main) { logoBitmap = bmp }
            }
        }
    }

    LaunchedEffect(cardData, photoBitmap, logoBitmap) {
        val (f, b) = withContext(Dispatchers.Default) {
            IdCardRenderer.renderFront(cardData, photoBitmap, logoBitmap, dpi = 220) to
                IdCardRenderer.renderBack(cardData, dpi = 220)
        }
        frontPreview = f
        backPreview = b
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "ID Card Studio",
                subtitle = "Front & Back • QR & Code 128 Barcode • Duplex PDF",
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
            // Side View Tabs
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Front Side", "Back Side", "Both Sides").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = previewTab == idx,
                        onClick = { previewTab = idx },
                        label = { Text(label) },
                        modifier = Modifier.testTag("id_card_tab_$idx")
                    )
                }
            }

            // Live Card Preview Canvas
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (previewTab == 2) 320.dp else 220.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    when (previewTab) {
                        0 -> frontPreview?.let {
                            Image(it.asImageBitmap(), "ID card front preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        1 -> backPreview?.let {
                            Image(it.asImageBitmap(), "ID card back preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        else -> Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            frontPreview?.let {
                                Image(it.asImageBitmap(), "Front", contentScale = ContentScale.Fit, modifier = Modifier.weight(1f))
                            }
                            backPreview?.let {
                                Image(it.asImageBitmap(), "Back", contentScale = ContentScale.Fit, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            statusMsg?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }

            // Template Picker
            SectionHeader("Card Template")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IdCardTemplate.entries.forEach { tpl ->
                    FilterChip(
                        selected = cardData.template == tpl,
                        onClick = {
                            cardData = cardData.copy(
                                template = tpl,
                                organizationName = tpl.defaultOrg,
                                roleOrClass = tpl.defaultRole,
                                accentColor = tpl.accentHex
                            )
                        },
                        label = { Text(tpl.label) }
                    )
                }
            }

            // Photo & Logo buttons
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f).testTag("id_pick_photo_button")
                ) {
                    Icon(Icons.Default.Person, contentDescription = "Add ID photo")
                    Spacer(Modifier.width(6.dp))
                    Text(if (photoBitmap == null) "Add Photo" else "Change Photo")
                }
                OutlinedButton(
                    onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f).testTag("id_pick_logo_button")
                ) {
                    Icon(Icons.Default.Badge, contentDescription = "Add logo")
                    Spacer(Modifier.width(6.dp))
                    Text(if (logoBitmap == null) "Add Logo" else "Change Logo")
                }
            }

            // Card Details Form
            SectionHeader("Card Details (Front & Back)")
            OutlinedTextField(
                value = cardData.organizationName,
                onValueChange = { cardData = cardData.copy(organizationName = it) },
                label = { Text("Organization / School / Header") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = cardData.fullName,
                onValueChange = { cardData = cardData.copy(fullName = it) },
                label = { Text("Full Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("id_name_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cardData.idNumber,
                    onValueChange = { cardData = cardData.copy(idNumber = it) },
                    label = { Text("ID Number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = cardData.roleOrClass,
                    onValueChange = { cardData = cardData.copy(roleOrClass = it) },
                    label = { Text("Role / Class") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = cardData.address,
                onValueChange = { cardData = cardData.copy(address = it) },
                label = { Text("Address") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cardData.phoneOrEmergency,
                    onValueChange = { cardData = cardData.copy(phoneOrEmergency = it) },
                    label = { Text("Emergency Phone") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = cardData.validityText,
                    onValueChange = { cardData = cardData.copy(validityText = it) },
                    label = { Text("Validity") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = cardData.customNote,
                onValueChange = { cardData = cardData.copy(customNote = it) },
                label = { Text("Back-Side Custom Note") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Layout, QR, Barcode & Brand Color Controls
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Portrait (Vertical) Layout", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = cardData.isVertical, onCheckedChange = { cardData = cardData.copy(isVertical = it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Include Front QR Code", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = cardData.includeQr, onCheckedChange = { cardData = cardData.copy(includeQr = it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Include Back Code 128 Barcode", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = cardData.includeBarcode, onCheckedChange = { cardData = cardData.copy(includeBarcode = it) })
                    }

                    Text("Card Accent Colour", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(
                            0xFF0F172A.toInt(),
                            0xFF0891B2.toInt(),
                            0xFF1D4ED8.toInt(),
                            0xFF047857.toInt(),
                            0xFFD97706.toInt(),
                            0xFFBE123C.toInt()
                        ).forEach { colorInt ->
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .border(
                                        if (cardData.accentColor == colorInt) 3.dp else 1.dp,
                                        if (cardData.accentColor == colorInt) MaterialTheme.colorScheme.onSurface else Color.LightGray,
                                        CircleShape
                                    )
                                    .clickable { cardData = cardData.copy(accentColor = colorInt) }
                            )
                        }
                    }
                }
            }

            // Export Double-Sided PDF & Direct Print
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val pdfFile = withContext(Dispatchers.Default) {
                                val f = IdCardRenderer.renderFront(cardData, photoBitmap, logoBitmap, dpi = 300)
                                val b = IdCardRenderer.renderBack(cardData, dpi = 300)
                                val out = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.projectsDir, "id_card", "pdf"
                                )
                                IdCardRenderer.exportDoubleSidedPdf(f, b, cardData, out)
                                f.recycle()
                                b.recycle()
                                out
                            }
                            viewModel.saveStudioProject(
                                title = "ID Card - ${cardData.fullName}",
                                type = ProjectType.ID_CARD,
                                file = pdfFile,
                                mimeType = "application/pdf",
                                summary = "${cardData.template.label} • ${cardData.idNumber}"
                            )
                            statusMsg = "Saved double-sided ID Card PDF: ${pdfFile.name}"
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("id_save_pdf_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Save ID card PDF")
                    Spacer(Modifier.width(6.dp))
                    Text("Save PDF")
                }
                Button(
                    onClick = {
                        scope.launch {
                            val pdfFile = withContext(Dispatchers.Default) {
                                val f = IdCardRenderer.renderFront(cardData, photoBitmap, logoBitmap, dpi = 300)
                                val b = IdCardRenderer.renderBack(cardData, dpi = 300)
                                val out = viewModel.repository.storage.createTimestampedFile(
                                    viewModel.repository.storage.spoolDir, "id_card_print", "pdf"
                                )
                                IdCardRenderer.exportDoubleSidedPdf(f, b, cardData, out)
                                f.recycle()
                                b.recycle()
                                out
                            }
                            viewModel.openPrintPreview(pdfFile, "application/pdf", "IDCard_${cardData.idNumber}")
                            onOpenPrintPreview()
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("id_direct_print_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Print ID card directly")
                    Spacer(Modifier.width(6.dp))
                    Text("Print Card")
                }
            }
        }
    }
}
