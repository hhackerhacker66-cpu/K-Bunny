package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.model.AppThemeMode
import com.example.data.model.ColorMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintQuality
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.CustomAccentPresets
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppSettingsScreen(
    viewModel: GopiPrintViewModel,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val stats by viewModel.storageStats.collectAsStateWithLifecycle()
    val savedPrinters by viewModel.savedPrinters.collectAsStateWithLifecycle()
    var feedbackMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.updatePreferences { it.copy(printNotifications = granted) }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.repository.exportLocalBackupJson()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray())
                        } != null
                    }.getOrDefault(false)
                }
                feedbackMsg = if (ok) "Backup exported successfully (printers + preferences)." else "Failed to write backup."
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val txt = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Could not read backup file.")
                        viewModel.repository.restoreLocalBackupJson(txt)
                    }
                }
                feedbackMsg = res.fold(
                    onSuccess = { count -> "Restored settings and $count saved printer(s) from backup." },
                    onFailure = { err -> "Backup restore failed: ${err.message}" }
                )
            }
        }
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                title = "App Settings",
                subtitle = "Themes • Defaults • Storage • Offline Privacy • About",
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
            feedbackMsg?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            // 1. Themes — Classic, Dark Premium, Colorful + Custom
            SectionHeader("App Theme", prefs.themeMode.label)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(AppThemeMode.CLASSIC, Color(0xFF1D63DC), Color(0xFFF4F7FC)),
                    Triple(AppThemeMode.DARK, Color(0xFF38BDF8), Color(0xFF090E1A)),
                    Triple(AppThemeMode.COLORFUL, Color(0xFF6D28D9), Color(0xFFEDE9FE))
                ).forEach { (mode, accent, previewBg) ->
                    val selected = prefs.themeMode == mode
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { viewModel.updatePreferences { it.copy(themeMode = mode) } }
                            .testTag("theme_chip_${mode.name.lowercase()}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(previewBg)
                                    .border(2.dp, accent, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                            }
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(AppThemeMode.LIGHT, AppThemeMode.BLUE, AppThemeMode.GREEN, AppThemeMode.CUSTOM).forEach { mode ->
                    FilterChip(
                        selected = prefs.themeMode == mode,
                        onClick = { viewModel.updatePreferences { it.copy(themeMode = mode) } },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                    )
                }
            }
            if (prefs.themeMode == AppThemeMode.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CustomAccentPresets.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    if (prefs.customAccentArgb == argb) 3.dp else 1.dp,
                                    if (prefs.customAccentArgb == argb) MaterialTheme.colorScheme.onBackground else Color.Gray,
                                    CircleShape
                                )
                                .clickable { viewModel.updatePreferences { it.copy(customAccentArgb = argb) } }
                        )
                    }
                }
            }

            // 2. Language
            SectionHeader("Language Preference", prefs.languageCode.uppercase())
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("en" to "English", "hi" to "हिन्दी", "te" to "తెలుగు", "ta" to "தமிழ்", "es" to "Español").forEach { (code, name) ->
                    FilterChip(
                        selected = prefs.languageCode == code,
                        onClick = { viewModel.updatePreferences { it.copy(languageCode = code) } },
                        label = { Text(name) }
                    )
                }
            }

            // 3. Default Printing & Scanner Settings
            SectionHeader("Print & Scanner Defaults")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Default Paper Size", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PaperSize.entries.forEach { sz ->
                            FilterChip(
                                selected = prefs.defaultPaperSize == sz,
                                onClick = { viewModel.updatePreferences { it.copy(defaultPaperSize = sz) } },
                                label = { Text(sz.name) }
                            )
                        }
                    }

                    Text("Default Print Quality", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PrintQuality.entries.forEach { q ->
                            FilterChip(
                                selected = prefs.defaultPrintQuality == q,
                                onClick = { viewModel.updatePreferences { it.copy(defaultPrintQuality = q) } },
                                label = { Text(q.label) }
                            )
                        }
                    }

                    if (savedPrinters.isNotEmpty()) {
                        Text("Default Saved Printer", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            savedPrinters.forEach { sp ->
                                FilterChip(
                                    selected = sp.isDefault,
                                    onClick = { viewModel.setDefaultPrinter(sp.id) },
                                    label = { Text(sp.name) }
                                )
                            }
                        }
                    }

                    Text("Default Scanner Resolution", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(150, 200, 300, 600).forEach { dpi ->
                            FilterChip(
                                selected = prefs.scannerDefaultDpi == dpi,
                                onClick = { viewModel.updatePreferences { it.copy(scannerDefaultDpi = dpi) } },
                                label = { Text("$dpi DPI") }
                            )
                        }
                    }

                    Text("Default Scanner Mode", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ColorMode.entries.forEach { cm ->
                            FilterChip(
                                selected = prefs.scannerDefaultColorMode == cm,
                                onClick = { viewModel.updatePreferences { it.copy(scannerDefaultColorMode = cm) } },
                                label = { Text(cm.label) }
                            )
                        }
                    }
                }
            }

            // 4. Notifications & Privacy
            SectionHeader("Notifications & Offline Privacy")
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Sound Notifications", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = prefs.soundNotifications,
                            onCheckedChange = { v -> viewModel.updatePreferences { it.copy(soundNotifications = v) } }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Print Completion Notifications", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = prefs.printNotifications,
                            onCheckedChange = { v ->
                                if (v && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updatePreferences { it.copy(printNotifications = v) }
                                }
                            }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Auto-Retry Recoverable Print Errors", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = prefs.autoRetryRecoverable,
                            onCheckedChange = { v -> viewModel.updatePreferences { it.copy(autoRetryRecoverable = v) } }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Duplicate Print Detection", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = prefs.duplicatePrintDetection,
                            onCheckedChange = { v -> viewModel.updatePreferences { it.copy(duplicatePrintDetection = v) } }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Auto-Clear Temporary Print Spool", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = prefs.autoClearTempFiles,
                            onCheckedChange = { v -> viewModel.updatePreferences { it.copy(autoClearTempFiles = v) } }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            "Strict Local Privacy: Zero Firebase, zero cloud servers, zero ads. Documents never leave your device unless you print or explicitly share them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5. Storage Management & Local Backup / Restore
            SectionHeader("Storage & Local Backup", viewModel.repository.storage.formatBytes(stats.totalBytes))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Projects: ${viewModel.repository.storage.formatBytes(stats.projectsBytes)} • " +
                            "Scans: ${viewModel.repository.storage.formatBytes(stats.scansBytes)} • " +
                            "Temp Cache: ${viewModel.repository.storage.formatBytes(stats.cacheBytes)} (${stats.fileCount} files)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { viewModel.clearTemporaryCache() },
                        modifier = Modifier.fillMaxWidth().testTag("settings_clear_cache_button")
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Temporary Spool & Camera Cache")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { exportBackupLauncher.launch("easy_print_backup.json") },
                            modifier = Modifier.weight(1f).testTag("settings_backup_button")
                        ) {
                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Backup")
                        }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(1f).testTag("settings_restore_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Restore")
                        }
                    }
                }
            }

            // 6. About EASY PRINT
            SectionHeader("About Application")
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                    .testTag("about_easy_print_card")
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_app_icon_1796987398437),
                        contentDescription = "Easy Print application emblem",
                        modifier = Modifier.size(68.dp).clip(RoundedCornerShape(16.dp))
                    )
                    com.example.ui.components.EasyPrintWordmark(
                        fontSize = androidx.compose.ui.unit.TextUnit(28f, androidx.compose.ui.unit.TextUnitType.Sp),
                        onDarkBackground = prefs.themeMode == AppThemeMode.DARK
                    )
                    Text(
                        text = "Professional Printing & Photo Studio",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Made by MANIDEEP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • ${viewModel.installedDrivers().size} Native Driver Modules • Independent Offline Engine",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
