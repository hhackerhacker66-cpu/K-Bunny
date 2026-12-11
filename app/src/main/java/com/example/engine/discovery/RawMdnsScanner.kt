package com.example.engine.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

data class MdnsDiscoveredRecord(
    val serviceName: String,
    val serviceType: String,
    val hostAddress: String,
    val port: Int,
    val txtRecords: Map<String, String> = emptyMap()
)

/**
 * Pure-Kotlin RFC 6762 / RFC 6763 mDNS / DNS-SD Multicast Scanner (UDP 224.0.0.251:5353).
 * Complements Android's NsdManager so printers are discovered reliably across routers and OEMs
 * (Xiaomi/MIUI, Realme/ColorOS, Oppo, Vivo, Samsung, Android 12–16) where NsdManager may drop services.
 */
object RawMdnsScanner {

    private const val MDNS_GROUP = "224.0.0.251"
    private const val MDNS_PORT = 5353

    val PRINTER_SERVICE_TYPES = listOf(
        "_ipp._tcp.local",
        "_ipps._tcp.local",
        "_pdl-datastream._tcp.local",
        "_printer._tcp.local",
        "_uscan._tcp.local",
        "_uscans._tcp.local"
    )

    data class MdnsScanOutcome(
        val records: List<MdnsDiscoveredRecord>,
        val permissionBlocked: Boolean = false,
        val errorMessage: String? = null
    )

    suspend fun scanOnce(
        networkInterface: NetworkInterface?,
        listenDurationMs: Long = 2600L,
        onRecord: (MdnsDiscoveredRecord) -> Unit = {}
    ): MdnsScanOutcome = withContext(Dispatchers.IO) {
        val ptrTargets = mutableMapOf<String, String>() // instanceFqdn -> serviceType
        val srvMap = mutableMapOf<String, Pair<String, Int>>() // instanceFqdn -> (targetHost, port)
        val txtMap = mutableMapOf<String, Map<String, String>>() // instanceFqdn -> txt map
        val hostIpMap = mutableMapOf<String, String>() // targetHost.lowercase() -> ipv4
        val emittedKeys = mutableSetOf<String>()
        val results = mutableListOf<MdnsDiscoveredRecord>()

        var socket: MulticastSocket? = null
        try {
            val groupAddr = InetAddress.getByName(MDNS_GROUP)
            socket = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
                soTimeout = 350
                timeToLive = 255
                if (networkInterface != null) {
                    runCatching { this.networkInterface = networkInterface }
                    runCatching { joinGroup(InetSocketAddress(groupAddr, MDNS_PORT), networkInterface) }
                } else {
                    @Suppress("DEPRECATION")
                    runCatching { joinGroup(groupAddr) }
                }
            }

            // Send PTR queries (request unicast + multicast responses) for all printer & scanner service types
            for (svc in PRINTER_SERVICE_TYPES) {
                val query = buildPtrQueryPacket(svc, unicastResponse = true)
                socket.send(DatagramPacket(query, query.size, groupAddr, MDNS_PORT))
            }

            val deadline = System.currentTimeMillis() + listenDurationMs
            val buf = ByteArray(4096)
            var secondWaveSent = false

            while (System.currentTimeMillis() < deadline) {
                if (!secondWaveSent && deadline - System.currentTimeMillis() < listenDurationMs / 2) {
                    secondWaveSent = true
                    for (svc in PRINTER_SERVICE_TYPES.take(4)) {
                        val query = buildPtrQueryPacket(svc, unicastResponse = false)
                        runCatching { socket.send(DatagramPacket(query, query.size, groupAddr, MDNS_PORT)) }
                    }
                }

                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val data = packet.data.copyOf(packet.length)
                    val senderIp = (packet.address as? Inet4Address)?.hostAddress
                    parseDnsResponse(data, ptrTargets, srvMap, txtMap, hostIpMap)

                    // Also associate sender IP if SRV exists without an explicit A record
                    assembleRecords(ptrTargets, srvMap, txtMap, hostIpMap, senderIp).forEach { rec ->
                        val key = "${rec.serviceType}|${rec.hostAddress}:${rec.port}|${rec.serviceName}"
                        if (emittedKeys.add(key)) {
                            results.add(rec)
                            onRecord(rec)
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue until listen deadline
                }
            }

            MdnsScanOutcome(records = results)
        } catch (e: SecurityException) {
            MdnsScanOutcome(
                records = results,
                permissionBlocked = true,
                errorMessage = "Local network / Nearby Devices permission blocked mDNS discovery (${e.message})."
            )
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val isPerm = msg.contains("EPERM", ignoreCase = true) ||
                msg.contains("Operation not permitted", ignoreCase = true) ||
                msg.contains("Permission denied", ignoreCase = true)
            MdnsScanOutcome(
                records = results,
                permissionBlocked = isPerm,
                errorMessage = if (isPerm) {
                    "Android blocked local network multicast (EPERM). Grant 'Nearby devices' permission in App Settings."
                } else {
                    "mDNS multicast scan note: ${e.message ?: e.javaClass.simpleName}"
                }
            )
        } finally {
            runCatching { socket?.close() }
        }
    }

    fun buildPtrQueryPacket(serviceName: String, unicastResponse: Boolean = true): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeShort(0x0000) // Transaction ID (0 for mDNS)
        out.writeShort(0x0000) // Flags (Standard query)
        out.writeShort(0x0001) // QDCOUNT = 1
        out.writeShort(0x0000) // ANCOUNT
        out.writeShort(0x0000) // NSCOUNT
        out.writeShort(0x0000) // ARCOUNT
        writeDnsName(out, serviceName)
        out.writeShort(12) // QTYPE = PTR (12)
        out.writeShort(if (unicastResponse) 0x8001 else 0x0001) // QCLASS = IN (+ QU bit)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeDnsName(out: DataOutputStream, name: String) {
        name.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(StandardCharsets.UTF_8)
            out.writeByte(bytes.size and 0x3F)
            out.write(bytes)
        }
        out.writeByte(0)
    }

    /**
     * Parses RFC 1035 / RFC 6762 DNS answer & additional records (PTR=12, TXT=16, SRV=33, A=1).
     */
    fun parseDnsResponse(
        data: ByteArray,
        ptrTargets: MutableMap<String, String>,
        srvMap: MutableMap<String, Pair<String, Int>>,
        txtMap: MutableMap<String, Map<String, String>>,
        hostIpMap: MutableMap<String, String>
    ) {
        if (data.size < 12) return
        val qdCount = readU16(data, 4)
        val anCount = readU16(data, 6)
        val nsCount = readU16(data, 8)
        val arCount = readU16(data, 10)
        var offset = 12

        // Skip question section
        repeat(qdCount) {
            val (_, next) = readDnsName(data, offset) ?: return
            offset = next + 4
            if (offset > data.size) return
        }

        val totalRecords = anCount + nsCount + arCount
        repeat(totalRecords) {
            val (rrName, afterName) = readDnsName(data, offset) ?: return
            if (afterName + 10 > data.size) return
            val rrType = readU16(data, afterName)
            val rdLength = readU16(data, afterName + 8)
            val rdataStart = afterName + 10
            val rdataEnd = rdataStart + rdLength
            if (rdataEnd > data.size) return

            when (rrType) {
                12 -> { // PTR
                    val (target, _) = readDnsName(data, rdataStart) ?: ("" to rdataEnd)
                    if (target.isNotBlank()) {
                        ptrTargets[target] = rrName.trimEnd('.')
                    }
                }
                33 -> { // SRV
                    if (rdLength >= 6) {
                        val port = readU16(data, rdataStart + 4)
                        val (targetHost, _) = readDnsName(data, rdataStart + 6) ?: ("" to rdataEnd)
                        if (targetHost.isNotBlank() && port > 0) {
                            srvMap[rrName.trimEnd('.')] = targetHost.trimEnd('.') to port
                        }
                    }
                }
                16 -> { // TXT
                    val map = mutableMapOf<String, String>()
                    var pos = rdataStart
                    while (pos < rdataEnd) {
                        val len = data[pos].toInt() and 0xFF
                        pos++
                        if (len == 0 || pos + len > rdataEnd) break
                        val entry = String(data, pos, len, StandardCharsets.UTF_8)
                        pos += len
                        val eq = entry.indexOf('=')
                        if (eq > 0) {
                            map[entry.substring(0, eq).lowercase()] = entry.substring(eq + 1)
                        }
                    }
                    if (map.isNotEmpty()) {
                        txtMap[rrName.trimEnd('.')] = map
                    }
                }
                1 -> { // A (IPv4)
                    if (rdLength == 4) {
                        val ip = "${data[rdataStart].toInt() and 0xFF}." +
                            "${data[rdataStart + 1].toInt() and 0xFF}." +
                            "${data[rdataStart + 2].toInt() and 0xFF}." +
                            "${data[rdataStart + 3].toInt() and 0xFF}"
                        hostIpMap[rrName.trimEnd('.').lowercase()] = ip
                    }
                }
            }
            offset = rdataEnd
        }
    }

    private fun assembleRecords(
        ptrTargets: Map<String, String>,
        srvMap: Map<String, Pair<String, Int>>,
        txtMap: Map<String, Map<String, String>>,
        hostIpMap: Map<String, String>,
        fallbackSenderIp: String?
    ): List<MdnsDiscoveredRecord> {
        val out = mutableListOf<MdnsDiscoveredRecord>()
        val allInstances = (ptrTargets.keys + srvMap.keys).toSet()
        for (instanceFqdn in allInstances) {
            val cleanFqdn = instanceFqdn.trimEnd('.')
            val srv = srvMap[cleanFqdn] ?: continue
            val (targetHost, port) = srv
            val ip = hostIpMap[targetHost.lowercase()] ?: fallbackSenderIp ?: continue
            if (ip.startsWith("127.") || ip == "0.0.0.0") continue

            val svcType = ptrTargets[cleanFqdn] ?: inferServiceType(cleanFqdn)
            if (svcType.isBlank()) continue
            val shortName = cleanFqdn.removeSuffix(".$svcType").trimEnd('.').ifBlank { cleanFqdn }
            out.add(
                MdnsDiscoveredRecord(
                    serviceName = shortName,
                    serviceType = svcType,
                    hostAddress = ip,
                    port = port,
                    txtRecords = txtMap[cleanFqdn].orEmpty()
                )
            )
        }
        return out
    }

    private fun inferServiceType(fqdn: String): String {
        val lower = fqdn.lowercase()
        return PRINTER_SERVICE_TYPES.firstOrNull { lower.endsWith(it) }.orEmpty()
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun readDnsName(data: ByteArray, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var offset = startOffset
        var endOffset = -1
        var jumps = 0

        while (offset < data.size && jumps < 16) {
            val len = data[offset].toInt() and 0xFF
            if (len == 0) {
                if (endOffset == -1) endOffset = offset + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (offset + 1 >= data.size) return null
                val ptr = ((len and 0x3F) shl 8) or (data[offset + 1].toInt() and 0xFF)
                if (endOffset == -1) endOffset = offset + 2
                offset = ptr
                jumps++
            } else {
                offset++
                if (offset + len > data.size) return null
                labels.add(String(data, offset, len, StandardCharsets.UTF_8))
                offset += len
            }
        }
        if (endOffset == -1) return null
        return labels.joinToString(".") to endOffset
    }
}
