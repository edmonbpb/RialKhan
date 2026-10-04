package com.rialkhan.app.data.network

import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class AntiSanctionDns(
    private var config: DnsConfig = DnsConfig()
) : Dns {

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val cacheTtlMs = 300_000L // 5 minutes

    data class CacheEntry(
        val addresses: List<InetAddress>,
        val timestamp: Long
    )

    fun updateConfig(newConfig: DnsConfig) {
        this.config = newConfig
        cache.clear()
    }

    fun getConfig(): DnsConfig = config

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && (now - cached.timestamp) < cacheTtlMs) {
            return cached.addresses
        }

        val dnsIps = config.getEffectiveIps()
        if (dnsIps.isEmpty()) {
            val systemResolved = Dns.SYSTEM.lookup(hostname)
            cache[hostname] = CacheEntry(systemResolved, now)
            return systemResolved
        }

        for (dnsIp in dnsIps) {
            try {
                val resolved = queryUdpDns(hostname, dnsIp, timeoutMs = 2500)
                if (resolved.isNotEmpty()) {
                    cache[hostname] = CacheEntry(resolved, now)
                    return resolved
                }
            } catch (_: Exception) {
                // Try next DNS IP
            }
        }

        // Fallback to system DNS if custom anti-sanction servers failed
        val fallback = Dns.SYSTEM.lookup(hostname)
        cache[hostname] = CacheEntry(fallback, now)
        return fallback
    }

    /**
     * Resolves IPv4 A records via standard RFC 1035 UDP DNS query on port 53.
     */
    fun queryUdpDns(hostname: String, dnsServerIp: String, timeoutMs: Int = 2500): List<InetAddress> {
        val socket = DatagramSocket()
        socket.soTimeout = timeoutMs

        try {
            val queryId = Random.nextInt(1, 0xFFFF)
            val queryBytes = buildDnsQuery(hostname, queryId)
            val serverAddr = InetAddress.getByName(dnsServerIp)
            val packet = DatagramPacket(queryBytes, queryBytes.size, serverAddr, 53)
            socket.send(packet)

            val buffer = ByteArray(1024)
            val responsePacket = DatagramPacket(buffer, buffer.size)
            socket.receive(responsePacket)

            return parseDnsResponse(buffer, responsePacket.length, queryId, hostname)
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        fun buildDnsQuery(hostname: String, queryId: Int): ByteArray {
            val baos = ByteArrayOutputStream()
            val dos = DataOutputStream(baos)

            // Header: ID (2B)
            dos.writeShort(queryId)
            // Flags: Standard query, recursion desired = 0x0100 (2B)
            dos.writeShort(0x0100)
            // QDCOUNT: 1 question (2B)
            dos.writeShort(1)
            // ANCOUNT, NSCOUNT, ARCOUNT: 0 (6B)
            dos.writeShort(0)
            dos.writeShort(0)
            dos.writeShort(0)

            // Question Section: QNAME
            val labels = hostname.split(".")
            for (label in labels) {
                val labelBytes = label.toByteArray(Charsets.US_ASCII)
                dos.writeByte(labelBytes.size)
                dos.write(labelBytes)
            }
            dos.writeByte(0) // Null terminator for domain name

            // QTYPE: 0x0001 (A Record) (2B)
            dos.writeShort(1)
            // QCLASS: 0x0001 (IN - Internet) (2B)
            dos.writeShort(1)

            dos.flush()
            return baos.toByteArray()
        }

        fun parseDnsResponse(
            data: ByteArray,
            length: Int,
            expectedQueryId: Int,
            hostname: String
        ): List<InetAddress> {
            if (length < 12) return emptyList()

            val id = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
            if (id != expectedQueryId) return emptyList()

            val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
            val rcode = flags and 0x000F
            if (rcode != 0) return emptyList() // Error response from DNS server

            val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
            val anCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
            if (anCount == 0) return emptyList()

            var offset = 12

            // Skip Question Section
            for (q in 0 until qdCount) {
                while (offset < length && data[offset].toInt() != 0) {
                    val len = data[offset].toInt() and 0xFF
                    offset += 1 + len
                }
                offset += 1 // Skip trailing 0
                offset += 4 // Skip QTYPE (2) and QCLASS (2)
            }

            val addresses = mutableListOf<InetAddress>()

            // Parse Answer Section
            for (a in 0 until anCount) {
                if (offset + 10 > length) break

                // Name pointer or label
                if ((data[offset].toInt() and 0xC0) == 0xC0) {
                    offset += 2 // Compressed 2-byte pointer
                } else {
                    while (offset < length && data[offset].toInt() != 0) {
                        val len = data[offset].toInt() and 0xFF
                        offset += 1 + len
                    }
                    offset += 1
                }

                if (offset + 10 > length) break

                val type = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
                val clazz = ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
                // Skip TTL (4 bytes)
                val rdLength = ((data[offset + 8].toInt() and 0xFF) shl 8) or (data[offset + 9].toInt() and 0xFF)
                offset += 10

                if (type == 1 && clazz == 1 && rdLength == 4 && offset + 4 <= length) {
                    val ipBytes = byteArrayOf(
                        data[offset],
                        data[offset + 1],
                        data[offset + 2],
                        data[offset + 3]
                    )
                    try {
                        val inetAddress = InetAddress.getByAddress(hostname, ipBytes)
                        addresses.add(inetAddress)
                    } catch (_: Exception) {
                    }
                }
                offset += rdLength
            }

            return addresses
        }
    }
}
