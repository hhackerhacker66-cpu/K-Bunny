package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.PrintJobStatus
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrintHistoryScreen(
    viewModel: GopiPrintViewModel,
    onBack: (() -> Unit)? = null,
    onOpenPrintPreview: () -> Unit
) {
    val history by viewModel.printHistory.collectAsStateWithLifecycle()
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault()) }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Print History",
                subtitle = "${history.size} locally logged print job(s)",
                onBack = onBack,
                actions = {
                    if (history.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.clearAllHistory() },
                            modifier = Modifier.testTag("history_clear_all_button")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear all print history")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (history.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStudioCard(
                    title = "No Print Jobs Yet",
                    message = "Every direct print job sent via USB OTG, Wi-Fi IPP, Wi-Fi Direct, or Android Print Framework is stored offline here for quick reprinting.",
                    icon = Icons.Default.History
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(history, key = { it.id }) { job ->
                    val statusColor = when (job.status) {
                        PrintJobStatus.COMPLETED.name -> StudioEmerald
                        PrintJobStatus.FAILED.name, PrintJobStatus.CANCELLED.name -> StudioCrimson
                        else -> StudioAmber
                    }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(job.documentName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Surface(
                                    color = statusColor.copy(alpha = 0.14f),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = job.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                "${job.printerName} • ${job.protocolUsed}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${dateFmt.format(Date(job.timestamp))} • ${job.pageCount} page(s) × ${job.copies} copy • ${job.paperSize}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (job.errorMessage.isNotBlank()) {
                                Text(
                                    job.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (job.status == PrintJobStatus.COMPLETED.name) MaterialTheme.colorScheme.onSurfaceVariant else StudioCrimson
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.retryHistoryJob(job, onOpenPrintPreview) },
                                    modifier = Modifier.testTag("history_reprint_${job.id}")
                                ) {
                                    Icon(Icons.Default.Print, contentDescription = "Print again", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (job.status == PrintJobStatus.FAILED.name) "Retry" else "Print Again")
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { viewModel.deleteHistoryJob(job.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete history entry", tint = StudioCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SavedProjectsScreen(
    viewModel: GopiPrintViewModel,
    onBack: () -> Unit,
    onOpenPrintPreview: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val projects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val dateFmt = remember { SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault()) }
    var filePendingExport by remember { mutableStateOf<File?>(null) }

    val exportDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val src = filePendingExport
        if (uri != null && src != null && src.exists()) {
            scope.launch {
                val ok = viewModel.repository.storage.exportFileToUri(src, uri)
                viewModel.showBanner(if (ok) "Exported ${src.name} to device storage." else "Export failed.")
            }
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "Saved Projects",
                subtitle = "Photos • Passport Sheets • ID Cards • Scans • PDFs",
                onBack = onBack
            )
        }
    ) { innerPadding ->
        if (projects.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStudioCard(
                    title = "No Saved Studio Projects",
                    message = "Save edited photos, passport layouts, double-sided ID cards, scanned PDFs, or processed documents to access and reprint them offline anytime.",
                    icon = Icons.Default.FolderSpecial
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(projects, key = { it.id }) { proj ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(proj.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        proj.projectType,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                "${proj.metadataSummary} • ${viewModel.repository.storage.formatBytes(proj.sizeBytes)} • ${dateFmt.format(Date(proj.updatedAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val file = File(proj.filePath)
                                        if (file.exists()) {
                                            viewModel.openPrintPreview(file, proj.mimeType, proj.title)
                                            onOpenPrintPreview()
                                        } else {
                                            viewModel.showBanner("Project file missing from local storage.")
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Print")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val file = File(proj.filePath)
                                        if (file.exists()) {
                                            filePendingExport = file
                                            exportDocLauncher.launch(file.name)
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export")
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { viewModel.deleteProject(proj) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete project", tint = StudioCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
