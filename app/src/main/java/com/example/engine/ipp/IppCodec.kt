package com.example.engine.ipp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

/**
 * RFC 8010 / RFC 8011 Binary IPP (Internet Printing Protocol) 2.0 Encoder & Decoder.
 * Supports Print-Job, Validate-Job, Get-Printer-Attributes (including ink/paper telemetry),
 * Get-Job-Attributes, Cancel-Job, Hold-Job (Pause), and Release-Job (Resume).
 */
object IppCodec {

    const val VERSION_MAJOR: Byte = 2
    const val VERSION_MINOR: Byte = 0

    // Operation IDs
    const val OP_PRINT_JOB: Short = 0x0002
    const val OP_VALIDATE_JOB: Short = 0x0004
    const val OP_CANCEL_JOB: Short = 0x0008
    const val OP_GET_JOB_ATTRIBUTES: Short = 0x0009
    const val OP_GET_PRINTER_ATTRIBUTES: Short = 0x000B
    const val OP_HOLD_JOB: Short = 0x000C
    const val OP_RELEASE_JOB: Short = 0x000D

    // Delimiter Tags
    const val TAG_OPERATION_ATTRIBUTES: Byte = 0x01
    const val TAG_JOB_ATTRIBUTES: Byte = 0x02
    const val TAG_END_OF_ATTRIBUTES: Byte = 0x03
    const val TAG_PRINTER_ATTRIBUTES: Byte = 0x04
    const val TAG_UNSUPPORTED_ATTRIBUTES: Byte = 0x05

    // Value Tags
    const val TAG_INTEGER: Byte = 0x21
    const val TAG_BOOLEAN: Byte = 0x22
    const val TAG_ENUM: Byte = 0x23
    const val TAG_TEXT_WITHOUT_LANG: Byte = 0x41
    const val TAG_NAME_WITHOUT_LANG: Byte = 0x42
    const val TAG_KEYWORD: Byte = 0x44
    const val TAG_URI: Byte = 0x45
    const val TAG_CHARSET: Byte = 0x47
    const val TAG_NATURAL_LANGUAGE: Byte = 0x48
    const val TAG_MIME_MEDIA_TYPE: Byte = 0x49

    data class IppResponse(
        val versionMajor: Int,
        val versionMinor: Int,
        val statusCode: Int,
        val requestId: Int,
        val attributes: Map<String, List<String>>
    ) {
        val isSuccess: Boolean get() = statusCode in 0x0000..0x00FF
        val isRecoverableBusy: Boolean get() = statusCode == 0x0502 || statusCode == 0x0507

        val statusMessage: String
            get() = when (statusCode) {
                0x0000 -> "successful-ok"
                0x0001 -> "successful-ok-ignored-or-substituted-attributes"
                0x0002 -> "successful-ok-conflicting-attributes"
                0x0400 -> "client-error-bad-request"
                0x0401 -> "client-error-forbidden"
                0x0402 -> "client-error-not-authenticated"
                0x0403 -> "client-error-not-authorized"
                0x0404 -> "client-error-not-possible"
                0x0406 -> "client-error-not-found"
                0x040A -> "client-error-document-format-not-supported"
                0x040B -> "client-error-attributes-or-values-not-supported"
                0x0500 -> "server-error-internal-error"
                0x0501 -> "server-error-operation-not-supported"
                0x0502 -> "server-error-service-unavailable"
                0x0507 -> "server-error-busy"
                else -> "ipp-status-0x${statusCode.toString(16).uppercase()}"
            }

        fun firstValue(name: String): String? = attributes[name]?.firstOrNull()
        fun allValues(name: String): List<String> = attributes[name].orEmpty()
    }

    fun encodeGetPrinterAttributes(
        printerUri: String,
        requestId: Int = 1
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, OP_GET_PRINTER_ATTRIBUTES, requestId)
        out.writeByte(TAG_OPERATION_ATTRIBUTES.toInt())
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANG, "requesting-user-name", "GopiPrint")

        val requested = listOf(
            "printer-make-and-model",
            "printer-state",
            "printer-state-reasons",
            "document-format-supported",
            "media-supported",
            "media-ready",
            "media-bottom-margin-supported",
            "color-supported",
            "sides-supported",
            "copies-supported",
            "marker-names",
            "marker-levels",
            "marker-low-levels",
            "printer-uri-supported"
        )
        requested.forEachIndexed { idx, attrName ->
            writeStringAttr(
                out,
                TAG_KEYWORD,
                if (idx == 0) "requested-attributes" else "",
                attrName
            )
        }
        out.writeByte(TAG_END_OF_ATTRIBUTES.toInt())
        out.flush()
        return baos.toByteArray()
    }

    fun encodePrintJobHeader(
        printerUri: String,
        jobName: String,
        documentFormat: String,
        copies: Int = 1,
        media: String? = null,
        colorMode: String? = null,
        sides: String? = null,
        qualityEnum: Int? = null,
        orientationEnum: Int? = null,
        requestId: Int = 2
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, OP_PRINT_JOB, requestId)

        out.writeByte(TAG_OPERATION_ATTRIBUTES.toInt())
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANG, "requesting-user-name", "GopiPrint")
        writeStringAttr(out, TAG_NAME_WITHOUT_LANG, "job-name", jobName.take(127))
        writeStringAttr(out, TAG_MIME_MEDIA_TYPE, "document-format", documentFormat)

        out.writeByte(TAG_JOB_ATTRIBUTES.toInt())
        if (copies > 1) {
            writeIntAttr(out, TAG_INTEGER, "copies", copies.coerceIn(1, 99))
        }
        if (!media.isNullOrBlank()) {
            writeStringAttr(out, TAG_KEYWORD, "media", media)
        }
        if (!colorMode.isNullOrBlank()) {
            writeStringAttr(out, TAG_KEYWORD, "print-color-mode", colorMode)
        }
        if (!sides.isNullOrBlank()) {
            writeStringAttr(out, TAG_KEYWORD, "sides", sides)
        }
        if (qualityEnum != null) {
            writeIntAttr(out, TAG_ENUM, "print-quality", qualityEnum)
        }
        if (orientationEnum != null) {
            writeIntAttr(out, TAG_ENUM, "orientation-requested", orientationEnum)
        }

        out.writeByte(TAG_END_OF_ATTRIBUTES.toInt())
        out.flush()
        return baos.toByteArray()
    }

    fun encodeCancelJob(printerUri: String, jobId: Int, requestId: Int = 3): ByteArray =
        encodeSimpleJobOp(OP_CANCEL_JOB, printerUri, jobId, requestId)

    fun encodeHoldJob(printerUri: String, jobId: Int, requestId: Int = 5): ByteArray =
        encodeSimpleJobOp(OP_HOLD_JOB, printerUri, jobId, requestId)

    fun encodeReleaseJob(printerUri: String, jobId: Int, requestId: Int = 6): ByteArray =
        encodeSimpleJobOp(OP_RELEASE_JOB, printerUri, jobId, requestId)

    fun encodeGetJobAttributes(printerUri: String, jobId: Int, requestId: Int = 4): ByteArray =
        encodeSimpleJobOp(OP_GET_JOB_ATTRIBUTES, printerUri, jobId, requestId)

    private fun encodeSimpleJobOp(opId: Short, printerUri: String, jobId: Int, requestId: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, opId, requestId)
        out.writeByte(TAG_OPERATION_ATTRIBUTES.toInt())
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeIntAttr(out, TAG_INTEGER, "job-id", jobId)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANG, "requesting-user-name", "GopiPrint")
        out.writeByte(TAG_END_OF_ATTRIBUTES.toInt())
        out.flush()
        return baos.toByteArray()
    }

    fun decodeResponse(bytes: ByteArray): IppResponse {
        require(bytes.size >= 8) { "Invalid IPP response: payload too short (${bytes.size} bytes)" }
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val major = input.readUnsignedByte()
        val minor = input.readUnsignedByte()
        val statusCode = input.readUnsignedShort()
        val requestId = input.readInt()

        val attrs = linkedMapOf<String, MutableList<String>>()
        var lastAttrName = ""

        while (input.available() > 0) {
            val tag = input.readUnsignedByte()
            if (tag == TAG_END_OF_ATTRIBUTES.toInt()) break
            if (tag in 0x00..0x0F) continue
            if (input.available() < 2) break
            val nameLen = input.readUnsignedShort()
            if (input.available() < nameLen) break
            val nameBytes = ByteArray(nameLen)
            if (nameLen > 0) input.readFully(nameBytes)
            val attrName = if (nameLen > 0) {
                String(nameBytes, StandardCharsets.UTF_8).also { lastAttrName = it }
            } else {
                lastAttrName
            }

            if (input.available() < 2) break
            val valLen = input.readUnsignedShort()
            if (input.available() < valLen) break
            val valBytes = ByteArray(valLen)
            if (valLen > 0) input.readFully(valBytes)

            val decodedValue = decodeValue(tag, valBytes)
            if (attrName.isNotEmpty() && decodedValue != null) {
                attrs.getOrPut(attrName) { mutableListOf() }.add(decodedValue)
            }
        }

        return IppResponse(
            versionMajor = major,
            versionMinor = minor,
            statusCode = statusCode,
            requestId = requestId,
            attributes = attrs
        )
    }

    private fun decodeValue(tag: Int, bytes: ByteArray): String? {
        return when (tag) {
            0x21, 0x23 -> {
                if (bytes.size == 4) {
                    val v = ((bytes[0].toInt() and 0xFF) shl 24) or
                        ((bytes[1].toInt() and 0xFF) shl 16) or
                        ((bytes[2].toInt() and 0xFF) shl 8) or
                        (bytes[3].toInt() and 0xFF)
                    v.toString()
                } else null
            }
            0x22 -> if (bytes.isNotEmpty()) (bytes[0].toInt() != 0).toString() else "false"
            0x33 -> {
                if (bytes.size == 8) {
                    val lo = ((bytes[0].toInt() and 0xFF) shl 24) or
                        ((bytes[1].toInt() and 0xFF) shl 16) or
                        ((bytes[2].toInt() and 0xFF) shl 8) or
                        (bytes[3].toInt() and 0xFF)
                    val hi = ((bytes[4].toInt() and 0xFF) shl 24) or
                        ((bytes[5].toInt() and 0xFF) shl 16) or
                        ((bytes[6].toInt() and 0xFF) shl 8) or
                        (bytes[7].toInt() and 0xFF)
                    "$lo-$hi"
                } else null
            }
            in 0x35..0x4F -> String(bytes, StandardCharsets.UTF_8)
            else -> null
        }
    }

    private fun writeHeader(out: DataOutputStream, opId: Short, requestId: Int) {
        out.writeByte(VERSION_MAJOR.toInt())
        out.writeByte(VERSION_MINOR.toInt())
        out.writeShort(opId.toInt())
        out.writeInt(requestId)
    }

    private fun writeStringAttr(out: DataOutputStream, tag: Byte, name: String, value: String) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag.toInt())
        out.writeShort(nameBytes.size)
        if (nameBytes.isNotEmpty()) out.write(nameBytes)
        out.writeShort(valBytes.size)
        if (valBytes.isNotEmpty()) out.write(valBytes)
    }

    private fun writeIntAttr(out: DataOutputStream, tag: Byte, name: String, value: Int) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag.toInt())
        out.writeShort(nameBytes.size)
        if (nameBytes.isNotEmpty()) out.write(nameBytes)
        out.writeShort(4)
        out.writeInt(value)
    }

    fun formatPrinterState(stateEnum: String?): String = when (stateEnum) {
        "3" -> "Idle (Ready)"
        "4" -> "Processing"
        "5" -> "Stopped"
        else -> "Unknown"
    }
}
