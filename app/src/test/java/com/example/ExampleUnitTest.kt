package com.example

import com.example.data.model.DuplexMode
import com.example.data.model.InkSupplyInfo
import com.example.data.model.PaperSize
import com.example.data.model.PrinterCapabilities
import com.example.engine.ipp.IppCodec
import com.example.engine.raster.RasterEncoders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

class ExampleUnitTest {

    @Test
    fun `IPP Print-Job, Hold-Job, Release-Job and supply telemetry decode accurately`() {
        val printReq = IppCodec.encodePrintJobHeader(
            printerUri = "ipp://192.168.1.50:631/ipp/print",
            jobName = "Invoice",
            documentFormat = "application/pdf",
            copies = 2,
            media = PaperSize.A4.ippMediaName,
            colorMode = "color",
            qualityEnum = 4,
            orientationEnum = 3,
            sides = DuplexMode.DUPLEX_LONG_EDGE.ippValue,
            requestId = 7
        )
        assertEquals(2.toByte(), printReq[0])
        assertEquals(0x03.toByte(), printReq.last())
        assertTrue(String(printReq, StandardCharsets.US_ASCII).contains("two-sided-long-edge"))

        val hold = IppCodec.encodeHoldJob("ipp://192.168.1.50:631/ipp/print", 99, 8)
        assertEquals(0x0C.toByte(), hold[3])

        val release = IppCodec.encodeReleaseJob("ipp://192.168.1.50:631/ipp/print", 99, 9)
        assertEquals(0x0D.toByte(), release[3])

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(2); out.writeByte(0)
        out.writeShort(0x0000)
        out.writeInt(7)
        out.writeByte(0x04)
        val k1 = "media-ready".toByteArray(StandardCharsets.UTF_8)
        val v1 = "na_index-4x6_4x6in".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x44); out.writeShort(k1.size); out.write(k1); out.writeShort(v1.size); out.write(v1)
        val k2 = "marker-levels".toByteArray(StandardCharsets.UTF_8)
        out.writeByte(0x21); out.writeShort(k2.size); out.write(k2); out.writeShort(4); out.writeInt(15)
        out.writeByte(0x03)
        out.flush()

        val decoded = IppCodec.decodeResponse(baos.toByteArray())
        assertTrue(decoded.isSuccess)
        assertEquals("na_index-4x6_4x6in", decoded.firstValue("media-ready"))
        assertEquals("15", decoded.firstValue("marker-levels"))
    }

    @Test
    fun `page range parsing, paper recommendation, and detected paper size work`() {
        assertEquals(listOf(0, 1, 2, 4), RasterEncoders.parsePageRange("1-3, 5", 6))
        assertEquals(listOf(0, 1, 2), RasterEncoders.parsePageRange("All", 3))
        assertEquals(PaperSize.PHOTO_4X6, RasterEncoders.recommendPaperSize(1800, 1200, isPhoto = true))
        assertEquals(PaperSize.A4, RasterEncoders.recommendPaperSize(2480, 3508, isPhoto = false))

        val caps = PrinterCapabilities(
            mediaReady = listOf("iso_a4_210x297mm"),
            inkSupplies = listOf(InkSupplyInfo("Black", 12, 15)),
            lowInkWarning = true
        )
        assertEquals(PaperSize.A4, caps.detectedPaperSize())
        assertTrue(caps.lowInkWarning)
        assertTrue(caps.inkSupplies.first().isLow)
    }
}
