package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StorageStats(
    val projectsBytes: Long,
    val scansBytes: Long,
    val cacheBytes: Long,
    val fileCount: Int
) {
    val totalBytes: Long get() = projectsBytes + scansBytes + cacheBytes
}

class LocalStorageManager(private val context: Context) {

    val projectsDir: File by lazy {
        File(context.filesDir, "gopi_projects").apply { mkdirs() }
    }
    val scansDir: File by lazy {
        File(context.filesDir, "gopi_scans").apply { mkdirs() }
    }
    val spoolDir: File by lazy {
        File(context.cacheDir, "gopi_spool").apply { mkdirs() }
    }
    val cameraDir: File by lazy {
        File(context.cacheDir, "gopi_camera").apply { mkdirs() }
    }
    val autoPrintDir: File by lazy {
        File(context.filesDir, "easy_autoprint_orders").apply { mkdirs() }
    }

    fun createTimestampedFile(dir: File, prefix: String, ext: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return File(dir, "${prefix}_${stamp}.${ext.trimStart('.')}")
    }

    fun getFileProviderUri(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    suspend fun saveBitmapAsJpeg(
        bitmap: Bitmap,
        dir: File = projectsDir,
        prefix: String = "photo",
        quality: Int = 94
    ): File = withContext(Dispatchers.IO) {
        val file = createTimestampedFile(dir, prefix, "jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        file
    }

    suspend fun saveBitmapAsPng(
        bitmap: Bitmap,
        dir: File = projectsDir,
        prefix: String = "studio"
    ): File = withContext(Dispatchers.IO) {
        val file = createTimestampedFile(dir, prefix, "png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        file
    }

    suspend fun copyUriToLocalFile(
        uri: Uri,
        dir: File = spoolDir,
        prefix: String = "import",
        extension: String = "bin"
    ): File = withContext(Dispatchers.IO) {
        val dest = createTimestampedFile(dir, prefix, extension)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open selected document stream.")
        dest
    }

    suspend fun exportFileToUri(sourceFile: File, targetUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } != null
        }.getOrDefault(false)
    }

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val projectFiles = projectsDir.listFiles().orEmpty().toList()
        val scanFiles = scansDir.listFiles().orEmpty().toList()
        val cacheFiles = spoolDir.listFiles().orEmpty().toList() + cameraDir.listFiles().orEmpty().toList()
        StorageStats(
            projectsBytes = projectFiles.sumOf { it.length() },
            scansBytes = scanFiles.sumOf { it.length() },
            cacheBytes = cacheFiles.sumOf { it.length() },
            fileCount = projectFiles.size + scanFiles.size + cacheFiles.size
        )
    }

    suspend fun clearTemporaryCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        val targets = spoolDir.listFiles().orEmpty().toList() + cameraDir.listFiles().orEmpty().toList()
        targets.forEach { f ->
            val len = f.length()
            if (f.delete()) freed += len
        }
        freed
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f))
        }
    }
}
