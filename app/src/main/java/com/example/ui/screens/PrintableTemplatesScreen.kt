package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperSize
import com.example.data.model.PrintSettings
import com.example.data.model.ProjectType
import com.example.studio.InvoiceData
import com.example.studio.InvoiceLineItem
import com.example.studio.NoticeFrameStyle
import com.example.studio.NoticePosterData
import com.example.studio.PrintableTemplateType
import com.example.studio.TemplateDocumentEngine
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

enum class FormsStudioTab(val label: String) {
    PAPER_FORMS("Paper Forms"),
    INVOICE("Invoice Maker"),
    NOTICE_LABEL("Notice & QR")
}

private val AccentSwatches = listOf(
    AndroidColor.rgb(29, 78, 216),   // Royal Blue
    AndroidColor.rgb(5, 150, 105),   // Emerald
    AndroidColor.rgb(220, 38, 38),   // Crimson
    AndroidColor.rgb(124, 58, 237),  // Violet
    AndroidColor.rgb(217, 119, 6),   // Amber
    AndroidColor.rgb(15, 23, 42)     // Classic Ink Black
)

@Composable
fun PrintableTemplatesScreen(
    viewModel: GopiPrintViewModel,
    initialTab: FormsStudioTab = FormsStudioTab.PAPER_FORMS,
    onBack: (() -> Unit)? = null,
    onOpenPrintPreview: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }

    // Tab 1: Paper Forms state
    var selectedTemplate by remember { mutableStateOf(PrintableTemplateType.RULED_NOTEBOOK) }
    var formPaperSize by remember { mutableStateOf(PaperSize.A4) }
    var formWideSpacing by remember { mutableStateOf(false) }
    var formTitle by remember { mutableStateOf("") }
    val nowCal = remember { Calendar.getInstance() }
    var calMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH)) }
    var calYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }

    // Tab 2: Invoice Maker state
    var invoice by remember { mutableStateOf(InvoiceData()) }
    var newItemDesc by remember { mutableStateOf("") }
    var newItemQty by remember { mutableStateOf("1") }
    var newItemRate by remember { mutableStateOf("50") }

    // Tab 3: Notice / Sign / Label state
    var notice by remember { mutableStateOf(NoticePosterData()) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val activePaperSize = when (activeTab) {
        FormsStudioTab.PAPER_FORMS -> formPaperSize
        FormsStudioTab.INVOICE -> PaperSize.A4
        FormsStudioTab.NOTICE_LABEL -> notice.paperSize
    }

    LaunchedEffect(
        activeTab, selectedTemplate, formPaperSize, formWideSpacing, formTitle, calMonth, calYear,
        invoice, notice
    ) {
        previewBitmap = withContext(Dispatchers.Default) {
            when (activeTab) {
                FormsStudioTab.PAPER_FORMS -> TemplateDocumentEngine.renderPrintableTemplate(
                    type = selectedTemplate,
                    paperSize = formPaperSize,
                    monthZeroBased = calMonth,
                    year = calYear,
                    wideSpacing = formWideSpacing,
                    titleText = formTitle,
                    dpi = 120
                )
                FormsStudioTab.INVOICE -> TemplateDocumentEngine.renderBusinessInvoice(
                    data = invoice,
                    paperSize = PaperSize.A4,
                    dpi = 120
                )
                FormsStudioTab.NOTICE_LABEL -> TemplateDocumentEngine.renderNoticePoster(
                    data = notice,
                    dpi = 120
                )
            }
        }
    }

    fun exportDocument(openPrint: Boolean) {
        scope.launch {
            val hiRes = withContext(Dispatchers.Default) {
                when (activeTab) {
                    FormsStudioTab.PAPER_FORMS -> TemplateDocumentEngine.renderPrintableTemplate(
                        type = selectedTemplate,
                        paperSize = formPaperSize,
                        monthZeroBased = calMonth,
                        year = calYear,
                        wideSpacing = formWideSpacing,
                        titleText = formTitle,
                        dpi = 220
                    )
                    FormsStudioTab.INVOICE -> TemplateDocumentEngine.renderBusinessInvoice(
                        data = invoice,
                        paperSize = PaperSize.A4,
                        dpi = 220
                    )
                    FormsStudioTab.NOTICE_LABEL -> TemplateDocumentEngine.renderNoticePoster(
                        data = notice,
                        dpi = 220
                    )
                }
            }
            val (prefix, title) = when (activeTab) {
                FormsStudioTab.PAPER_FORMS -> "form_${selectedTemplate.name.lowercase()}" to selectedTemplate.label
                FormsStudioTab.INVOICE -> "invoice_${invoice.invoiceNumber.replace(Regex("[^A-Za-z0-9]"), "_")}" to "Invoice ${invoice.invoiceNumber}"
                FormsStudioTab.NOTICE_LABEL -> "notice_poster" to notice.headline.ifBlank { "Printable Notice" }
            }
            val pdfFile = withContext(Dispatchers.IO) {
                val out = viewModel.repository.storage.createTimestampedFile(
                    viewModel.repository.storage.projectsDir,
                    prefix,
                    "pdf"
                )
                TemplateDocumentEngine.exportBitmapToSinglePagePdf(hiRes, activePaperSize, out)
            }
            hiRes.recycle()

            viewModel.saveStudioProject(
                title = title,
                type = ProjectType.PRINTABLE_FORM,
                file = pdfFile,
                mimeType = "application/pdf",
                pageCount = 1,
                summary = "${activeTab.label} • ${activePaperSize.name}"
            )
            if (openPrint) {
                viewModel.openPrintPreview(
                    file = pdfFile,
                    mimeType = "application/pdf",
                    documentName = title,
                    customSettings = PrintSettings(paperSize = activePaperSize)
                )
                onOpenPrintPreview()
            } else {
                feedback = "Saved '$title' PDF to Saved Projects."
            }
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Forms, Invoice & Notice",
                subtitle = "100% Offline Printable Templates • Real PDF Output",
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = activeTab.ordinal) {
                FormsStudioTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = { Text(tab.label, maxLines = 1) },
                        icon = {
                            Icon(
                                when (tab) {
                                    FormsStudioTab.PAPER_FORMS -> Icons.Default.Description
                                    FormsStudioTab.INVOICE -> Icons.Default.ReceiptLong
                                    FormsStudioTab.NOTICE_LABEL -> Icons.Default.Campaign
                                },
                                contentDescription = tab.label,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("forms_tab_${tab.name.lowercase()}")
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                feedback?.let { msg ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                    }
                }

                // Live Elevated Paper Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    previewBitmap?.let { bmp ->
                        Surface(
                            shadowElevation = 6.dp,
                            shape = RoundedCornerShape(4.dp),
                            color = Color.White,
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .aspectRatio(activePaperSize.aspectRatio)
                                .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(4.dp))
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Printable document preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // Action Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { exportDocument(openPrint = false) },
                        modifier = Modifier.weight(1f).testTag("forms_save_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save PDF")
                    }
                    Button(
                        onClick = { exportDocument(openPrint = true) },
                        modifier = Modifier.weight(1.25f).testTag("forms_print_now_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Print Directly")
                    }
                }

                // Tab-specific controls
                when (activeTab) {
                    FormsStudioTab.PAPER_FORMS -> {
                        SectionHeader("Choose Printable Sheet", selectedTemplate.label)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PrintableTemplateType.entries.forEach { t ->
                                FilterChip(
                                    selected = selectedTemplate == t,
                                    onClick = { selectedTemplate = t },
                                    label = { Text(t.label) },
                                    modifier = Modifier.testTag("template_chip_${t.name.lowercase()}")
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Paper Size", style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(PaperSize.A4, PaperSize.A5, PaperSize.LETTER).forEach { sz ->
                                        FilterChip(
                                            selected = formPaperSize == sz,
                                            onClick = { formPaperSize = sz },
                                            label = { Text(sz.name) }
                                        )
                                    }
                                }

                                if (selectedTemplate == PrintableTemplateType.RULED_NOTEBOOK ||
                                    selectedTemplate == PrintableTemplateType.GRAPH_GRID
                                ) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text(
                                            if (selectedTemplate == PrintableTemplateType.GRAPH_GRID) "Wide 10mm Grid (off = 5mm)" else "Wide Ruled (off = College)",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Switch(checked = formWideSpacing, onCheckedChange = { formWideSpacing = it })
                                    }
                                }

                                if (selectedTemplate == PrintableTemplateType.MONTHLY_CALENDAR) {
                                    val months = remember { DateFormatSymbols(Locale.US).shortMonths.take(12) }
                                    Text("Select Month & Year", style = MaterialTheme.typography.titleSmall)
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        months.forEachIndexed { idx, mName ->
                                            FilterChip(
                                                selected = calMonth == idx,
                                                onClick = { calMonth = idx },
                                                label = { Text(mName) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        (2025..2029).forEach { yr ->
                                            FilterChip(
                                                selected = calYear == yr,
                                                onClick = { calYear = yr },
                                                label = { Text(yr.toString()) }
                                            )
                                        }
                                    }
                                }

                                if (selectedTemplate == PrintableTemplateType.RULED_NOTEBOOK ||
                                    selectedTemplate == PrintableTemplateType.DAILY_TODO ||
                                    selectedTemplate == PrintableTemplateType.MUSIC_STAFF
                                ) {
                                    OutlinedTextField(
                                        value = formTitle,
                                        onValueChange = { formTitle = it },
                                        label = { Text("Optional Sheet Header Title") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    FormsStudioTab.INVOICE -> {
                        SectionHeader(
                            "Invoice & Receipt Details",
                            String.format(Locale.US, "%s%.2f", invoice.currencySymbol, invoice.grandTotal)
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = invoice.businessName,
                                    onValueChange = { invoice = invoice.copy(businessName = it) },
                                    label = { Text("Shop / Business Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = invoice.businessAddress,
                                    onValueChange = { invoice = invoice.copy(businessAddress = it) },
                                    label = { Text("Address & Phone") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = invoice.customerName,
                                        onValueChange = { invoice = invoice.copy(customerName = it) },
                                        label = { Text("Customer Name") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.2f)
                                    )
                                    OutlinedTextField(
                                        value = invoice.invoiceNumber,
                                        onValueChange = { invoice = invoice.copy(invoiceNumber = it) },
                                        label = { Text("Invoice #") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.9f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Currency:", style = MaterialTheme.typography.labelMedium)
                                    listOf("₹", "$", "€", "£").forEach { sym ->
                                        FilterChip(
                                            selected = invoice.currencySymbol == sym,
                                            onClick = { invoice = invoice.copy(currencySymbol = sym) },
                                            label = { Text(sym) }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("GST/Tax:", style = MaterialTheme.typography.labelMedium)
                                    listOf(0.0, 5.0, 12.0, 18.0).forEach { pct ->
                                        FilterChip(
                                            selected = invoice.taxPercent == pct,
                                            onClick = { invoice = invoice.copy(taxPercent = pct) },
                                            label = { Text("${pct.toInt()}%") }
                                        )
                                    }
                                }
                                AccentColorRow(
                                    selected = invoice.accentColor,
                                    onSelect = { invoice = invoice.copy(accentColor = it) }
                                )

                                // Itemized Rows
                                SectionHeader("Line Items", "${invoice.items.size} item(s)")
                                invoice.items.forEachIndexed { idx, item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            "${item.description} (${item.quantity} × ${invoice.currencySymbol}${item.unitPrice})",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                invoice = invoice.copy(items = invoice.items.filterIndexed { i, _ -> i != idx })
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Remove item", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = newItemDesc,
                                        onValueChange = { newItemDesc = it },
                                        label = { Text("Item") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.6f)
                                    )
                                    OutlinedTextField(
                                        value = newItemQty,
                                        onValueChange = { newItemQty = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Qty") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(0.65f)
                                    )
                                    OutlinedTextField(
                                        value = newItemRate,
                                        onValueChange = { newItemRate = it },
                                        label = { Text("Rate") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(0.85f)
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (newItemDesc.isNotBlank()) {
                                            val q = newItemQty.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                            val r = newItemRate.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                                            invoice = invoice.copy(items = invoice.items + InvoiceLineItem(newItemDesc.trim(), q, r))
                                            newItemDesc = ""
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("invoice_add_item_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Line Item")
                                }
                            }
                        }
                    }

                    FormsStudioTab.NOTICE_LABEL -> {
                        SectionHeader("Quick Presets")
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    notice = notice.copy(
                                        headline = "FREE WI-FI",
                                        body = "Network: MyShop_WiFi\nPassword: EasyPrint2026\n\nScan the QR code below to connect.",
                                        qrContent = "WIFI:T:WPA;S:MyShop_WiFi;P:EasyPrint2026;;",
                                        footer = "Ask reception for assistance",
                                        frameStyle = NoticeFrameStyle.BANNER,
                                        accentColor = AccentSwatches[0]
                                    )
                                },
                                label = { Text("Wi-Fi QR Sign") }
                            )
                            FilterChip(
                                selected = false,
                                onClick = {
                                    notice = notice.copy(
                                        headline = "PARKING STRICTLY PROHIBITED",
                                        body = "NO PARKING IN FRONT OF GATE.\nVehicles will be towed at owner's risk.",
                                        qrContent = "",
                                        footer = "By Order — Management",
                                        frameStyle = NoticeFrameStyle.DOUBLE_FRAME,
                                        accentColor = AccentSwatches[2]
                                    )
                                },
                                label = { Text("No Parking Sign") }
                            )
                            FilterChip(
                                selected = false,
                                onClick = {
                                    notice = notice.copy(
                                        headline = "SHIP TO",
                                        body = "Recipient Name\nHouse No. 42, Main Street\nCity - 500001\nPhone: +91 98765 43210",
                                        qrContent = "",
                                        footer = "FRAGILE • HANDLE WITH CARE",
                                        paperSize = PaperSize.PHOTO_4X6,
                                        frameStyle = NoticeFrameStyle.CLEAN_BORDER,
                                        centered = false,
                                        accentColor = AccentSwatches[5]
                                    )
                                },
                                label = { Text("Address Label (4×6)") }
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = notice.headline,
                                    onValueChange = { notice = notice.copy(headline = it) },
                                    label = { Text("Headline") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = notice.body,
                                    onValueChange = { notice = notice.copy(body = it) },
                                    label = { Text("Message / Notice Body") },
                                    minLines = 3,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = notice.qrContent,
                                    onValueChange = { notice = notice.copy(qrContent = it) },
                                    label = { Text("Optional Scannable QR Code Text / Link / Wi-Fi") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = notice.footer,
                                    onValueChange = { notice = notice.copy(footer = it) },
                                    label = { Text("Optional Footer / Phone") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("Paper Size", style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(PaperSize.A4, PaperSize.A5, PaperSize.PHOTO_4X6).forEach { sz ->
                                        FilterChip(
                                            selected = notice.paperSize == sz,
                                            onClick = { notice = notice.copy(paperSize = sz) },
                                            label = { Text(sz.name) }
                                        )
                                    }
                                }
                                Text("Frame Style", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    NoticeFrameStyle.entries.forEach { st ->
                                        FilterChip(
                                            selected = notice.frameStyle == st,
                                            onClick = { notice = notice.copy(frameStyle = st) },
                                            label = { Text(st.label) }
                                        )
                                    }
                                }
                                AccentColorRow(
                                    selected = notice.accentColor,
                                    onSelect = { notice = notice.copy(accentColor = it) }
                                )
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Center Align Text", style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = notice.centered, onCheckedChange = { notice = notice.copy(centered = it) })
                                }
                                Text("Text Scale (${(notice.textScale * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = notice.textScale,
                                    onValueChange = { notice = notice.copy(textScale = it) },
                                    valueRange = 0.7f..1.45f
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun AccentColorRow(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Color:", style = MaterialTheme.typography.labelMedium)
        AccentSwatches.forEach { argb ->
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (selected == argb) 3.dp else 1.dp,
                        color = if (selected == argb) MaterialTheme.colorScheme.onSurface else Color.Gray,
                        shape = CircleShape
                    )
                    .clickable { onSelect(argb) }
            )
        }
    }
}
