package com.example.engine.queue

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.PrintJobEntity
import com.example.data.model.ActivePrintJob
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobStatus
import com.example.data.model.PrintSettings
import com.example.data.model.PrinterTransport
import com.example.data.repository.GopiPrintRepository
import com.example.engine.drivers.PrinterDriverRegistry
import com.example.engine.ipp.IppClient
import com.example.engine.raster.RasterEncoders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Direct Print Queue & Execution Engine for GOPI PRINT.
 * Supports:
 *  - Immediate & Scheduled print jobs
 *  - Pause, Resume (local queue + IPP Hold-Job / Release-Job), and Cancel (including IPP Cancel-Job)
 *  - Automatic retry with backoff for recoverable network/busy errors
 *  - SHA-256 duplicate print fingerprinting
 *  - Honest Android job completion notifications (fired ONLY after real printer response)
 */
class DirectPrintEngine(
    private val context: Context,
    private val repository: GopiPrintRepository,
    private val driverRegistry: PrinterDriverRegistry,
    private val ippClient: IppClient
) {
    companion object {
        private const val CHANNEL_ID = "gopi_print_jobs"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = mutableMapOf<Long, JobHandle>()

    private data class JobHandle(
        val printer: DiscoveredPrinter,
        @Volatile var job: Job? = null,
        @Volatile var pausedLocally: Boolean = false
    )

    private val _activeQueue = MutableStateFlow<List<ActivePrintJob>>(emptyList())
    val activeQueue: StateFlow<List<ActivePrintJob>> = _activeQueue.asStateFlow()

    init {
        ensureNotificationChannel()
    }

    suspend fun computeContentFingerprint(file: File, settings: PrintSettings): String =
        withContext(Dispatchers.IO) {
            runCatching {
                val md = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    var n = input.read(buf)
                    while (n > 0) {
                        md.update(buf, 0, n)
                        n = input.read(buf)
                    }
                }
                md.update("${settings.paperSize.name}|${settings.colorMode.name}|${settings.pageRange}|${settings.copies}".toByteArray())
                md.digest().joinToString("") { "%02x".format(it) }.take(24)
            }.getOrDefault("")
        }

    fun submitPrintJob(
        sourceFile: File,
        mimeType: String,
        documentName: String,
        printer: DiscoveredPrinter,
        settings: PrintSettings,
        scheduleDelayMinutes: Int = 0,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        scope.launch {
            val prefs = repository.preferencesFlow.first()
            val fingerprint = computeContentFingerprint(sourceFile, settings)
            val driver = driverRegistry.resolveDriver(printer)

            if (!printer.isCompatible || driver == null) {
                val reason = printer.incompatibilityReason.ifBlank {
                    "Printer '${printer.name}' does not support any implemented protocol (${printer.protocol.label})."
                }
                repository.recordPrintJob(
                    PrintJobEntity(
                        documentName = documentName,
                        sourceFilePath = sourceFile.absolutePath,
                        mimeType = mimeType,
                        contentHash = fingerprint,
                        pageCount = 1,
                        copies = settings.copies,
                        paperSize = settings.paperSize.label,
                        colorMode = settings.colorMode.label,
                        quality = settings.quality.label,
                        printerId = printer.id,
                        printerName = printer.name,
                        protocolUsed = printer.protocol.label,
                        status = PrintJobStatus.FAILED.name,
                        errorMessage = reason
                    )
                )
                withContext(Dispatchers.Main) { onComplete(false, reason) }
                return@launch
            }

            // Remember last used printer automatically
            repository.settingsStore.updatePreferences { it.copy(lastUsedPrinterId = printer.id) }

            val scheduledAt = if (scheduleDelayMinutes > 0) {
                System.currentTimeMillis() + scheduleDelayMinutes * 60_000L
            } else null

            val initialStatus = if (scheduledAt != null) PrintJobStatus.SCHEDULED else PrintJobStatus.PREPARING

            val historyId = repository.recordPrintJob(
                PrintJobEntity(
                    documentName = documentName,
                    sourceFilePath = sourceFile.absolutePath,
                    mimeType = mimeType,
                    contentHash = fingerprint,
                    pageCount = 1,
                    copies = settings.copies,
                    paperSize = settings.paperSize.label,
                    colorMode = settings.colorMode.label,
                    quality = settings.quality.label,
                    printerId = printer.id,
                    printerName = printer.name,
                    protocolUsed = driver.displayName,
                    status = initialStatus.name,
                    errorMessage = if (scheduledAt != null) "Scheduled in $scheduleDelayMinutes min" else ""
                )
            )

            val isIpp = printer.transport == PrinterTransport.WIFI_IPP || printer.transport == PrinterTransport.WIFI_DIRECT

            updateActiveJob(
                ActivePrintJob(
                    localId = historyId,
                    documentName = documentName,
                    printerName = printer.name,
                    printerTransport = printer.transport,
                    protocolLabel = driver.displayName,
                    totalPages = 1,
                    completedPages = 0,
                    copies = settings.copies,
                    status = initialStatus,
                    progress = 0.05f,
                    statusDetail = if (scheduledAt != null) "Scheduled — starts in $scheduleDelayMinutes min" else "Preparing document...",
                    scheduledAtMillis = scheduledAt,
                    supportsPauseResume = isIpp || scheduledAt != null
                )
            )

            val handle = JobHandle(printer)
            runningJobs[historyId] = handle
            handle.job = scope.launch {
                val pages = mutableListOf<Bitmap>()
                try {
                    // Wait for scheduled time if scheduled, respecting local pause
                    if (scheduledAt != null) {
                        while (System.currentTimeMillis() < scheduledAt || handle.pausedLocally) {
                            val remainSec = ((scheduledAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                            val detail = if (handle.pausedLocally) {
                                "Paused in print queue"
                            } else {
                                "Scheduled — ${remainSec / 60}m ${remainSec % 60}s remaining"
                            }
                            updateJobState(
                                historyId,
                                if (handle.pausedLocally) PrintJobStatus.PAUSED else PrintJobStatus.SCHEDULED,
                                0.05f,
                                detail
                            )
                            delay(1000)
                        }
                    }

                    // Respect local pause before transmission
                    while (handle.pausedLocally) {
                        updateJobState(historyId, PrintJobStatus.PAUSED, 0.1f, "Paused before sending")
                        delay(500)
                    }

                    updateJobState(historyId, PrintJobStatus.RASTERIZING, 0.15f, "Rendering print sheets...")
                    val rendered = renderSourceToPrintSheets(sourceFile, mimeType, settings)
                    pages.addAll(rendered)
                    if (pages.isEmpty()) {
                        throw IllegalStateException("No printable pages found in $documentName.")
                    }

                    updateActiveJob(
                        _activeQueue.value.first { it.localId == historyId }.copy(
                            totalPages = pages.size,
                            status = PrintJobStatus.CONNECTING,
                            progress = 0.25f,
                            statusDetail = "Connecting to ${printer.name}..."
                        )
                    )

                    val maxAttempts = if (prefs.autoRetryRecoverable) 3 else 1
                    var attempt = 0
                    var finalResult = driver.printPages(context, printer, documentName, pages, settings) { detail, prog ->
                        updateJobState(historyId, PrintJobStatus.PRINTING, prog, detail)
                    }

                    while (!finalResult.success && finalResult.recoverable && attempt + 1 < maxAttempts) {
                        attempt++
                        val backoffMs = 2500L * attempt
                        updateJobState(
                            historyId,
                            PrintJobStatus.RETRYING,
                            0.2f,
                            "Recoverable issue (${finalResult.message}). Reconnecting attempt ${attempt + 1}/$maxAttempts...",
                            retryCount = attempt
                        )
                        delay(backoffMs)
                        while (handle.pausedLocally) {
                            updateJobState(historyId, PrintJobStatus.PAUSED, 0.2f, "Paused before retry")
                            delay(500)
                        }
                        finalResult = driver.printPages(context, printer, documentName, pages, settings) { detail, prog ->
                            updateJobState(historyId, PrintJobStatus.PRINTING, prog, detail, retryCount = attempt)
                        }
                    }

                    if (finalResult.success) {
                        val totalPgs = pages.size.coerceAtLeast(1)
                        var reportedCompleted = totalPgs

                        // Poll real IPP Get-Job-Attributes when supported to show live page completion
                        val jobId = finalResult.ippJobId
                        if (isIpp && jobId != null) {
                            updateJobState(
                                historyId,
                                PrintJobStatus.PRINTING,
                                0.85f,
                                "Sent to ${printer.name} (Job #$jobId). Checking live printer progress...",
                                ippJobId = jobId,
                                completedPages = 0
                            )
                            repeat(5) {
                                delay(1200L)
                                val live = ippClient.queryJobProgress(
                                    host = printer.hostAddress,
                                    port = printer.port,
                                    resourcePath = printer.resourcePath,
                                    useTls = printer.useTls,
                                    jobId = jobId
                                ) ?: return@repeat
                                val donePgs = live.completedPages.coerceIn(0, totalPgs)
                                reportedCompleted = donePgs
                                val liveProg = (0.85f + 0.14f * (donePgs.toFloat() / totalPgs.toFloat())).coerceAtMost(0.99f)
                                updateJobState(
                                    historyId,
                                    PrintJobStatus.PRINTING,
                                    liveProg,
                                    "${live.jobStateLabel} ($donePgs/$totalPgs pages)",
                                    ippJobId = jobId,
                                    completedPages = donePgs
                                )
                                if (live.isTerminal) return@repeat
                            }
                            if (reportedCompleted == 0) reportedCompleted = totalPgs
                        }

                        updateJobState(
                            historyId,
                            PrintJobStatus.COMPLETED,
                            1f,
                            finalResult.message,
                            ippJobId = finalResult.ippJobId,
                            completedPages = reportedCompleted
                        )
                        repository.updatePrintJobStatus(historyId, PrintJobStatus.COMPLETED.name, finalResult.message)
                        if (prefs.printNotifications) {
                            postCompletionNotification(documentName, printer.name, true, finalResult.message)
                        }
                        withContext(Dispatchers.Main) { onComplete(true, finalResult.message) }
                    } else {
                        updateJobState(historyId, PrintJobStatus.FAILED, 0f, finalResult.message)
                        repository.updatePrintJobStatus(historyId, PrintJobStatus.FAILED.name, finalResult.message)
                        if (prefs.printNotifications) {
                            postCompletionNotification(documentName, printer.name, false, finalResult.message)
                        }
                        withContext(Dispatchers.Main) { onComplete(false, finalResult.message) }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    updateJobState(historyId, PrintJobStatus.CANCELLED, 0f, "Cancelled by user")
                    repository.updatePrintJobStatus(historyId, PrintJobStatus.CANCELLED.name, "Cancelled by user")
                    throw e
                } catch (e: Exception) {
                    val err = e.message ?: "Unexpected print error"
                    updateJobState(historyId, PrintJobStatus.FAILED, 0f, err)
                    repository.updatePrintJobStatus(historyId, PrintJobStatus.FAILED.name, err)
                    withContext(Dispatchers.Main) { onComplete(false, err) }
                } finally {
                    pages.forEach { if (!it.isRecycled) it.recycle() }
                    runningJobs.remove(historyId)
                }
            }
        }
    }

    fun pauseJob(localId: Long) {
        val active = _activeQueue.value.firstOrNull { it.localId == localId } ?: return
        val handle = runningJobs[localId]
        handle?.pausedLocally = true
        if (active.ippJobId != null && handle != null &&
            (handle.printer.transport == PrinterTransport.WIFI_IPP || handle.printer.transport == PrinterTransport.WIFI_DIRECT)
        ) {
            scope.launch {
                val held = ippClient.holdJob(
                    host = handle.printer.hostAddress,
                    port = handle.printer.port,
                    resourcePath = handle.printer.resourcePath,
                    useTls = handle.printer.useTls,
                    jobId = active.ippJobId
                )
                updateJobState(
                    localId,
                    PrintJobStatus.PAUSED,
                    active.progress,
                    if (held) "Printer accepted IPP Hold-Job (Paused)" else "Paused in local queue"
                )
            }
        } else {
            updateJobState(localId, PrintJobStatus.PAUSED, active.progress, "Paused in local queue")
        }
    }

    fun resumeJob(localId: Long) {
        val active = _activeQueue.value.firstOrNull { it.localId == localId } ?: return
        val handle = runningJobs[localId]
        handle?.pausedLocally = false
        if (active.ippJobId != null && handle != null &&
            (handle.printer.transport == PrinterTransport.WIFI_IPP || handle.printer.transport == PrinterTransport.WIFI_DIRECT)
        ) {
            scope.launch {
                val released = ippClient.releaseJob(
                    host = handle.printer.hostAddress,
                    port = handle.printer.port,
                    resourcePath = handle.printer.resourcePath,
                    useTls = handle.printer.useTls,
                    jobId = active.ippJobId
                )
                updateJobState(
                    localId,
                    PrintJobStatus.PRINTING,
                    active.progress,
                    if (released) "Printer accepted IPP Release-Job (Resumed)" else "Resumed"
                )
            }
        } else {
            updateJobState(localId, PrintJobStatus.QUEUED, active.progress, "Resumed in print queue")
        }
    }

    fun cancelJob(localId: Long) {
        val active = _activeQueue.value.firstOrNull { it.localId == localId }
        val handle = runningJobs[localId]
        handle?.job?.cancel()
        if (active?.ippJobId != null && handle != null) {
            val printer = handle.printer
            if (printer.transport == PrinterTransport.WIFI_IPP || printer.transport == PrinterTransport.WIFI_DIRECT) {
                scope.launch {
                    ippClient.cancelJob(
                        host = printer.hostAddress,
                        port = printer.port,
                        resourcePath = printer.resourcePath,
                        useTls = printer.useTls,
                        jobId = active.ippJobId
                    )
                }
            }
        }
        updateJobState(localId, PrintJobStatus.CANCELLED, 0f, "Print job cancelled")
        scope.launch {
            repository.updatePrintJobStatus(localId, PrintJobStatus.CANCELLED.name, "Cancelled by user")
        }
    }

    fun dismissCompletedJob(localId: Long) {
        _activeQueue.value = _activeQueue.value.filterNot { it.localId == localId }
    }

    private fun renderSourceToPrintSheets(
        sourceFile: File,
        mimeType: String,
        settings: PrintSettings
    ): List<Bitmap> {
        val dpi = settings.quality.dpi.coerceIn(150, 300)
        return if (mimeType.contains("pdf", ignoreCase = true) || sourceFile.extension.equals("pdf", ignoreCase = true)) {
            RasterEncoders.rasterizePdfPages(sourceFile, settings, dpi)
        } else {
            val bmp = BitmapFactory.decodeFile(sourceFile.absolutePath)
                ?: throw IllegalStateException("Unable to decode image file: ${sourceFile.name}")
            val (w, h) = RasterEncoders.computePaperPixelSize(settings, dpi)
            val sheet = RasterEncoders.layoutBitmapOnPrintSheet(bmp, settings, w, h)
            bmp.recycle()
            listOf(sheet)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Easy Print Jobs",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Real-time notifications when physical printers complete or report print job errors."
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun postCompletionNotification(docName: String, printerName: String, success: Boolean, detail: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(if (success) "Printed: $docName" else "Print Failed: $docName")
                .setContentText("$printerName • $detail")
                .setAutoCancel(true)
                .build()
            nm.notify(System.currentTimeMillis().toInt(), notif)
        }
    }

    private fun updateActiveJob(job: ActivePrintJob) {
        val current = _activeQueue.value.toMutableList()
        val idx = current.indexOfFirst { it.localId == job.localId }
        if (idx >= 0) current[idx] = job else current.add(0, job)
        _activeQueue.value = current
    }

    private fun updateJobState(
        localId: Long,
        status: PrintJobStatus,
        progress: Float,
        detail: String,
        ippJobId: Int? = null,
        retryCount: Int? = null,
        completedPages: Int? = null
    ) {
        val current = _activeQueue.value.toMutableList()
        val idx = current.indexOfFirst { it.localId == localId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                status = status,
                progress = progress,
                statusDetail = detail,
                ippJobId = ippJobId ?: current[idx].ippJobId,
                retryCount = retryCount ?: current[idx].retryCount,
                completedPages = completedPages ?: current[idx].completedPages
            )
            _activeQueue.value = current
        }
    }
}
