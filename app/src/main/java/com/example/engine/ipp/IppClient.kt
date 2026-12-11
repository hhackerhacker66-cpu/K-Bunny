package com.example.engine.ipp

import android.content.Context
import com.example.data.model.InkSupplyInfo
import com.example.data.model.PrintSettings
import com.example.data.model.PrinterCapabilities
import com.example.engine.discovery.WifiPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Native HTTP/HTTPS (IPP / IPPS) Client for direct Wi-Fi / LAN / Wi-Fi Direct printing.
 * - Dynamically binds to the active Wi-Fi Network SocketFactory so Wi-Fi Direct & routerless
 *   printers work reliably even when cellular mobile data is enabled on Android.
 * - Supports local-network self-signed TLS certificates, real ink/paper supply telemetry,
 *   Duplex sides negotiation, live Get-Job-Attributes progress polling, and Hold/Release/Cancel.
 */
class IppClient(
    private val context: Context? = null
) {

    companion object {
        private val IPP_MEDIA_TYPE = "application/ipp".toMediaType()

        fun buildLocalPrinterHttpClient(
            timeoutSeconds: Long = 15L,
            socketFactory: SocketFactory? = null
        ): OkHttpClient {
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            }
            val builder = OkHttpClient.Builder()
                .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier { hostname, _ -> isLocalNetworkHost(hostname) }
            if (socketFactory != null) {
                builder.socketFactory(socketFactory)
            }
            return builder.build()
        }

        fun isLocalNetworkHost(host: String): Boolean {
            if (host.endsWith(".local", ignoreCase = true) || host == "localhost") return true
            return runCatching {
                val addr = InetAddress.getByName(host)
                addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress
            }.getOrDefault(false)
        }
    }

    private val defaultClient: OkHttpClient = buildLocalPrinterHttpClient()

    private fun clientForLocalPrinter(timeoutSeconds: Long = 15L): OkHttpClient {
        val ctx = context ?: return defaultClient
        val wifiNet = runCatching {
            WifiPermissionHelper.inspectActiveWifiNetwork(ctx).wifiNetwork
        }.getOrNull()
        return if (wifiNet != null) {
            buildLocalPrinterHttpClient(
                timeoutSeconds = timeoutSeconds,
                socketFactory = wifiNet.socketFactory
            )
        } else {
            defaultClient
        }
    }

    data class IppPrintResult(
        val success: Boolean,
        val jobId: Int? = null,
        val statusCode: Int = -1,
        val recoverable: Boolean = false,
        val message: String
    )

    data class IppJobProgress(
        val jobState: Int,
        val jobStateLabel: String,
        val completedPages: Int,
        val isTerminal: Boolean,
        val isCompletedSuccessfully: Boolean
    )

    suspend fun probePrinterCapabilities(
        host: String,
        port: Int = 631,
        resourcePath: String = "/ipp/print",
        useTls: Boolean = false,
        timeoutSeconds: Long = 6L
    ): Result<PrinterCapabilities> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val httpScheme = if (useTls) "https" else "http"
            val ippScheme = if (useTls) "ipps" else "ipp"
            val httpUrl = "$httpScheme://$host:$port$cleanPath"
            val ippUri = "$ippScheme://$host:$port$cleanPath"

            val payload = IppCodec.encodeGetPrinterAttributes(ippUri)
            val request = Request.Builder()
                .url(httpUrl)
                .post(
                    object : RequestBody() {
                        override fun contentType() = IPP_MEDIA_TYPE
                        override fun contentLength() = payload.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            sink.write(payload)
                        }
                    }
                )
                .build()

            clientForLocalPrinter(timeoutSeconds).newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} from $httpUrl (${response.message})")
                }
                val body = response.body?.bytes()
                    ?: throw IOException("Empty IPP response from $httpUrl")
                val ippResp = IppCodec.decodeResponse(body)
                if (!ippResp.isSuccess) {
                    throw IOException("IPP error: ${ippResp.statusMessage}")
                }
                val makeModel = ippResp.firstValue("printer-make-and-model").orEmpty()
                val formats = ippResp.allValues("document-format-supported")
                val media = ippResp.allValues("media-supported")
                val mediaReady = ippResp.allValues("media-ready")
                val marginsSupported = ippResp.allValues("media-bottom-margin-supported")
                val state = IppCodec.formatPrinterState(ippResp.firstValue("printer-state"))
                val reasons = ippResp.allValues("printer-state-reasons")
                val color = ippResp.firstValue("color-supported")?.equals("true", ignoreCase = true) ?: true
                val sides = ippResp.allValues("sides-supported")
                val maxCopies = ippResp.firstValue("copies-supported")
                    ?.substringAfter("-", "99")?.toIntOrNull() ?: 99

                val markerNames = ippResp.allValues("marker-names")
                val markerLevels = ippResp.allValues("marker-levels").mapNotNull { it.toIntOrNull() }
                val markerLows = ippResp.allValues("marker-low-levels").mapNotNull { it.toIntOrNull() }
                val supplies = markerNames.mapIndexed { idx, name ->
                    InkSupplyInfo(
                        name = name,
                        levelPercent = markerLevels.getOrElse(idx) { -1 },
                        lowThreshold = markerLows.getOrElse(idx) { 15 }.coerceIn(5, 30)
                    )
                }

                val lowPaper = reasons.any {
                    it.contains("media-empty", ignoreCase = true) ||
                        it.contains("media-needed", ignoreCase = true) ||
                        it.contains("media-low", ignoreCase = true)
                }
                val lowInk = supplies.any { it.isLow } || reasons.any {
                    it.contains("marker-supply-low", ignoreCase = true) ||
                        it.contains("marker-supply-empty", ignoreCase = true) ||
                        it.contains("toner-low", ignoreCase = true) ||
                        it.contains("ink-low", ignoreCase = true)
                }

                PrinterCapabilities(
                    makeAndModel = makeModel,
                    printerState = state,
                    stateReasons = reasons.filterNot { it.equals("none", ignoreCase = true) },
                    supportedFormats = formats,
                    supportedMedia = media,
                    mediaReady = mediaReady,
                    supportsColor = color,
                    supportsDuplex = sides.any { it.contains("two-sided", ignoreCase = true) },
                    supportsBorderless = marginsSupported.any { it == "0" },
                    maxCopies = maxCopies,
                    inkSupplies = supplies,
                    lowPaperWarning = lowPaper,
                    lowInkWarning = lowInk,
                    compatibilityNote = if (formats.isEmpty()) {
                        "IPP reachable (${if (useTls) "IPPS TLS" else "IPP"}; will use PWG Raster/PDF)"
                    } else {
                        "Verified ${if (useTls) "IPPS" else "IPP"}: ${formats.take(4).joinToString(", ")}"
                    }
                )
            }
        }
    }

    suspend fun sendPrintJob(
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        jobName: String,
        documentFormat: String,
        documentBytes: ByteArray,
        settings: PrintSettings,
        onProgress: (Float) -> Unit = {}
    ): IppPrintResult = withContext(Dispatchers.IO) {
        try {
            val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val httpScheme = if (useTls) "https" else "http"
            val ippScheme = if (useTls) "ipps" else "ipp"
            val httpUrl = "$httpScheme://$host:$port$cleanPath"
            val ippUri = "$ippScheme://$host:$port$cleanPath"

            val ippHeader = IppCodec.encodePrintJobHeader(
                printerUri = ippUri,
                jobName = jobName,
                documentFormat = documentFormat,
                copies = settings.copies,
                media = settings.paperSize.ippMediaName,
                colorMode = settings.colorMode.ippValue,
                sides = settings.duplexMode.ippValue,
                qualityEnum = settings.quality.ippValue,
                orientationEnum = settings.orientation.ippValue
            )

            val totalBytes = (ippHeader.size + documentBytes.size).toLong()
            val body = object : RequestBody() {
                override fun contentType() = IPP_MEDIA_TYPE
                override fun contentLength() = totalBytes
                override fun writeTo(sink: BufferedSink) {
                    sink.write(ippHeader)
                    var offset = 0
                    val chunk = 16 * 1024
                    while (offset < documentBytes.size) {
                        val toWrite = minOf(chunk, documentBytes.size - offset)
                        sink.write(documentBytes, offset, toWrite)
                        offset += toWrite
                        onProgress((ippHeader.size + offset).toFloat() / totalBytes.toFloat())
                    }
                    sink.flush()
                }
            }

            val request = Request.Builder().url(httpUrl).post(body).build()
            clientForLocalPrinter(20L).newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext IppPrintResult(
                        success = false,
                        recoverable = response.code in listOf(408, 502, 503, 504),
                        message = "Printer rejected HTTP request (${response.code} ${response.message})"
                    )
                }
                val respBytes = response.body?.bytes()
                    ?: return@withContext IppPrintResult(false, recoverable = true, message = "Empty IPP Print-Job response")
                val ippResp = IppCodec.decodeResponse(respBytes)
                val jobId = ippResp.firstValue("job-id")?.toIntOrNull()
                if (ippResp.isSuccess) {
                    IppPrintResult(
                        success = true,
                        jobId = jobId,
                        statusCode = ippResp.statusCode,
                        message = "Accepted by printer (${ippResp.statusMessage}${jobId?.let { ", Job #$it" } ?: ""})"
                    )
                } else {
                    IppPrintResult(
                        success = false,
                        jobId = jobId,
                        statusCode = ippResp.statusCode,
                        recoverable = ippResp.isRecoverableBusy,
                        message = "IPP Print-Job failed: ${ippResp.statusMessage}"
                    )
                }
            }
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val detail = if (msg.contains("EPERM", ignoreCase = true) || e is SecurityException) {
                "Local network access blocked by Android. Grant 'Nearby devices' permission in App Settings."
            } else {
                "Network IPP transmission failed: ${e.message ?: e.javaClass.simpleName}"
            }
            IppPrintResult(
                success = false,
                recoverable = e is java.net.SocketTimeoutException || e is java.net.ConnectException,
                message = detail
            )
        }
    }

    /**
     * Queries real print progress (completed pages & job state) from an IPP printer via Get-Job-Attributes.
     */
    suspend fun queryJobProgress(
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        jobId: Int
    ): IppJobProgress? = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val httpScheme = if (useTls) "https" else "http"
            val ippScheme = if (useTls) "ipps" else "ipp"
            val httpUrl = "$httpScheme://$host:$port$cleanPath"
            val ippUri = "$ippScheme://$host:$port$cleanPath"
            val payload = IppCodec.encodeGetJobAttributes(ippUri, jobId)
            val request = Request.Builder()
                .url(httpUrl)
                .post(
                    object : RequestBody() {
                        override fun contentType() = IPP_MEDIA_TYPE
                        override fun contentLength() = payload.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            sink.write(payload)
                        }
                    }
                )
                .build()
            clientForLocalPrinter(5L).newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                val ipp = IppCodec.decodeResponse(bytes)
                if (!ipp.isSuccess) return@runCatching null
                val state = ipp.firstValue("job-state")?.toIntOrNull() ?: 5
                val completed = ipp.firstValue("job-impressions-completed")?.toIntOrNull()
                    ?: ipp.firstValue("job-media-sheets-completed")?.toIntOrNull()
                    ?: 0
                val label = when (state) {
                    3 -> "Pending in printer"
                    4 -> "Held in printer"
                    5 -> "Printing on paper"
                    6 -> "Stopped"
                    7 -> "Cancelled"
                    8 -> "Aborted"
                    9 -> "Completed"
                    else -> "Processing"
                }
                IppJobProgress(
                    jobState = state,
                    jobStateLabel = label,
                    completedPages = completed,
                    isTerminal = state in 7..9,
                    isCompletedSuccessfully = state == 9
                )
            }
        }.getOrNull()
    }

    suspend fun cancelJob(host: String, port: Int, resourcePath: String, useTls: Boolean, jobId: Int): Boolean =
        executeJobControlOp(host, port, resourcePath, useTls) { uri -> IppCodec.encodeCancelJob(uri, jobId) }

    suspend fun holdJob(host: String, port: Int, resourcePath: String, useTls: Boolean, jobId: Int): Boolean =
        executeJobControlOp(host, port, resourcePath, useTls) { uri -> IppCodec.encodeHoldJob(uri, jobId) }

    suspend fun releaseJob(host: String, port: Int, resourcePath: String, useTls: Boolean, jobId: Int): Boolean =
        executeJobControlOp(host, port, resourcePath, useTls) { uri -> IppCodec.encodeReleaseJob(uri, jobId) }

    private suspend fun executeJobControlOp(
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        encoder: (String) -> ByteArray
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val httpScheme = if (useTls) "https" else "http"
            val ippScheme = if (useTls) "ipps" else "ipp"
            val httpUrl = "$httpScheme://$host:$port$cleanPath"
            val ippUri = "$ippScheme://$host:$port$cleanPath"
            val payload = encoder(ippUri)
            val request = Request.Builder()
                .url(httpUrl)
                .post(
                    object : RequestBody() {
                        override fun contentType() = IPP_MEDIA_TYPE
                        override fun contentLength() = payload.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            sink.write(payload)
                        }
                    }
                )
                .build()
            clientForLocalPrinter(8L).newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val bytes = resp.body?.bytes() ?: return@runCatching false
                IppCodec.decodeResponse(bytes).isSuccess
            }
        }.getOrDefault(false)
    }
}
