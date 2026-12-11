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

    @Test
    fun `RawMdnsScanner builds PTR query and parses PTR, SRV, TXT, A DNS-SD responses`() {
        val query = com.example.engine.discovery.RawMdnsScanner.buildPtrQueryPacket("_ipp._tcp.local", unicastResponse = true)
        assertTrue(query.size > 20)
        assertEquals(0.toByte(), query[0])
        assertEquals(1.toByte(), query[5]) // QDCOUNT = 1

        // Construct a genuine RFC 6762 mDNS response containing PTR + SRV + TXT + A records
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeShort(0x0000) // ID
        out.writeShort(0x8400) // Flags (Response, Authoritative)
        out.writeShort(0)      // QDCOUNT
        out.writeShort(4)      // ANCOUNT = 4 (PTR, SRV, TXT, A)
        out.writeShort(0)      // NSCOUNT
        out.writeShort(0)      // ARCOUNT

        fun writeLabels(name: String) {
            name.split('.').forEach { lbl ->
                val b = lbl.toByteArray(StandardCharsets.UTF_8)
                out.writeByte(b.size)
                out.write(b)
            }
            out.writeByte(0)
        }

        // 1. PTR: _ipp._tcp.local -> HP589._ipp._tcp.local
        writeLabels("_ipp._tcp.local")
        out.writeShort(12); out.writeShort(1); out.writeInt(120)
        val ptrTargetBaos = ByteArrayOutputStream()
        DataOutputStream(ptrTargetBaos).apply {
            listOf("HP589", "_ipp", "_tcp", "local").forEach {
                val b = it.toByteArray(StandardCharsets.UTF_8)
                writeByte(b.size); write(b)
            }
            writeByte(0); flush()
        }
        val ptrBytes = ptrTargetBaos.toByteArray()
        out.writeShort(ptrBytes.size); out.write(ptrBytes)

        // 2. SRV: HP589._ipp._tcp.local -> port 631, target hp589.local
        writeLabels("HP589._ipp._tcp.local")
        out.writeShort(33); out.writeShort(1); out.writeInt(120)
        val srvBaos = ByteArrayOutputStream()
        DataOutputStream(srvBaos).apply {
            writeShort(0); writeShort(0); writeShort(631)
            listOf("hp589", "local").forEach {
                val b = it.toByteArray(StandardCharsets.UTF_8)
                writeByte(b.size); write(b)
            }
            writeByte(0); flush()
        }
        val srvBytes = srvBaos.toByteArray()
        out.writeShort(srvBytes.size); out.write(srvBytes)

        // 3. TXT: rp=ipp/print, ty=HP Smart Tank 589
        writeLabels("HP589._ipp._tcp.local")
        out.writeShort(16); out.writeShort(1); out.writeInt(120)
        val t1 = "rp=ipp/print".toByteArray(StandardCharsets.UTF_8)
        val t2 = "ty=HP Smart Tank 589".toByteArray(StandardCharsets.UTF_8)
        out.writeShort(t1.size + 1 + t2.size + 1)
        out.writeByte(t1.size); out.write(t1)
        out.writeByte(t2.size); out.write(t2)

        // 4. A: hp589.local -> 192.168.1.45
        writeLabels("hp589.local")
        out.writeShort(1); out.writeShort(1); out.writeInt(120)
        out.writeShort(4)
        out.writeByte(192); out.writeByte(168); out.writeByte(1); out.writeByte(45)
        out.flush()

        val ptrs = mutableMapOf<String, String>()
        val srvs = mutableMapOf<String, Pair<String, Int>>()
        val txts = mutableMapOf<String, Map<String, String>>()
        val ips = mutableMapOf<String, String>()
        com.example.engine.discovery.RawMdnsScanner.parseDnsResponse(baos.toByteArray(), ptrs, srvs, txts, ips)

        assertEquals("_ipp._tcp.local", ptrs["HP589._ipp._tcp.local"])
        assertEquals("hp589.local" to 631, srvs["HP589._ipp._tcp.local"])
        assertEquals("ipp/print", txts["HP589._ipp._tcp.local"]?.get("rp"))
        assertEquals("192.168.1.45", ips["hp589.local"])
    }

    @Test
    fun `WifiPermissionHelper selects correct runtime permission across Android 12 to Android 16`() {
        val perms12 = com.example.engine.discovery.WifiPermissionHelper.requiredDiscoveryPermissions(sdkInt = 31)
        assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION"), perms12.toList())

        val perms13 = com.example.engine.discovery.WifiPermissionHelper.requiredDiscoveryPermissions(sdkInt = 33)
        assertEquals(listOf("android.permission.NEARBY_WIFI_DEVICES"), perms13.toList())

        val perms16 = com.example.engine.discovery.WifiPermissionHelper.requiredDiscoveryPermissions(sdkInt = 36)
        assertEquals(listOf("android.permission.NEARBY_WIFI_DEVICES"), perms16.toList())
    }
}
