package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_printers")
data class SavedPrinterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val model: String,
    val transport: String,
    val protocol: String,
    val hostAddress: String,
    val port: Int,
    val resourcePath: String,
    val useTls: Boolean,
    val usbVendorId: Int,
    val usbProductId: Int,
    val usbDeviceName: String,
    val supportsScanning: Boolean,
    val scannerProtocol: String,
    val scannerBaseUrl: String,
    val driverId: String,
    val defaultPaperSize: String,
    val defaultQuality: String,
    val isDefault: Boolean,
    val lastTestedAt: Long,
    val lastStatusMessage: String
)

@Entity(tableName = "print_history")
data class PrintJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentName: String,
    val sourceFilePath: String,
    val mimeType: String,
    val contentHash: String = "",
    val pageCount: Int,
    val copies: Int,
    val paperSize: String,
    val colorMode: String,
    val quality: String,
    val printerId: String,
    val printerName: String,
    val protocolUsed: String,
    val status: String,
    val errorMessage: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_projects")
data class SavedProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val projectType: String,
    val filePath: String,
    val thumbnailPath: String,
    val mimeType: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val metadataSummary: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "print_presets")
data class PrintPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val paperSize: String,
    val orientation: String,
    val colorMode: String,
    val quality: String,
    val margins: String,
    val borderless: Boolean,
    val duplexMode: String,
    val scaleMode: String,
    val photosPerSheet: Int,
    val copies: Int,
    val createdAt: Long = System.currentTimeMillis()
)
