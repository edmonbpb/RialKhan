package com.rialkhan.app.data.network

import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

open class AntiSanctionDns(
    private var config: DnsConfig = DnsConfig()
) : Dns {

    private val cache = ConcurrentHashMap<String, CacheEntry>()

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
        if (cached != null && (now - cached.timestamp) < CACHE_TTL_MS) {
            return cached.addresses
        }

        val dnsIps = config.getEffectiveIps()
        if (dnsIps.isEmpty()) {
            val systemResolved = Dns.SYSTEM.lookup(hostname)
            cache[hostname] = CacheEntry(systemResolved, now)
            return systemResolved
        }

        for (dnsIp in dnsIps) {
            // UDP first, then TCP on the SAME server: an operator firewall that drops UDP port 53
            // almost always still allows TCP port 53 to the very same resolver.
            val viaUdp = try {
                queryUdpDns(hostname, dnsIp, timeoutMs = 2500)
            } catch (_: Exception) {
                emptyList()
            }
            if (viaUdp.isNotEmpty()) {
                cache[hostname] = CacheEntry(viaUdp, now)
                return viaUdp
            }

            val viaTcp = try {
                queryTcpDns(hostname, dnsIp, timeoutMs = 2500)
            } catch (_: Exception) {
                emptyList()
            }
            if (viaTcp.isNotEmpty()) {
                cache[hostname] = CacheEntry(viaTcp, now)
                return viaTcp
            }
        }

        // B-45 — Deliberately still no fallback to Dns.SYSTEM: that would hand the lookup back to the
        // poisoned ISP resolver and silently undo this whole module. The row's other option (fall back
        // AND say so on screen) was NOT taken in this wave on purpose — the disclosure lives in files
        // this change does not own (AppNetworkManager.kt, ReceiptVisionScanner.kt,
        // NetworkSettingsScreen.kt), and a fallback without that disclosure is exactly the silent
        // substitution class the register has closed several times. What this line does own is the
        // sentence, and it now says only what this class measured: port 53 stayed silent. The 2026-10-09
        // measurement (docs/ISSUES.md B-45) had ICMP answering in 428 ms and 443 ms and TCP 443 to
        // generativelanguage.googleapis.com open, so "the internet or the route to Google is down" was
        // a false accusation, not a diagnosis.
        throw IOException(dnsFailureMessage(dnsIps))
    }

    /**
     * Resolves IPv4 A records via standard RFC 1035 UDP DNS query on port 53.
     */
    open fun queryUdpDns(hostname: String, dnsServerIp: String, timeoutMs: Int = 2500): List<InetAddress> {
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

    /**
     * DNS over TCP port 53 (RFC 1035 4.2.2). Same query message and same parser as the UDP path;
     * only the wire framing differs. Used when the carrier blocks UDP.
     */
    open fun queryTcpDns(hostname: String, dnsServerIp: String, timeoutMs: Int = 2500): List<InetAddress> {
        val socket = Socket()
        val queryId = Random.nextInt(1, 0xFFFF)
        val queryBytes = buildDnsQuery(hostname, queryId)

        try {
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(dnsServerIp, 53), timeoutMs)

            // TCP has no message boundaries, so the 2-byte length prefix tells the server one
            // complete DNS message follows; the query bytes themselves are unchanged.
            socket.outputStream.write(buildTcpFrame(queryBytes))
            socket.outputStream.flush()

            val input = DataInputStream(socket.inputStream)
            val prefix = ByteArray(2)
            input.readFully(prefix)

            val payloadLength = tcpPayloadLength(prefix)
            if (payloadLength < 12) {
                return emptyList()
            }

            val response = ByteArray(payloadLength)
            input.readFully(response)

            return parseDnsResponse(response, payloadLength, queryId, hostname)
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        /** SPEC.md §5 — the in-memory resolver cache expires after ten minutes. */
        const val CACHE_TTL_MS = 600_000L

        /**
         * B-45 — the only transport fact this class is allowed to assert: neither UDP nor TCP on port
         * 53 answered for these servers. Kept verbatim from the pre-B-45 sentence, because it was
         * already true; what was never true is what the caller used to conclude from it.
         */
        const val PORT_53_SILENT_DETAIL_FA = "هیچ‌کدام از سرورهای دی‌ان‌اس پاسخ ندادند (UDP و TCP پورت ۵۳): "

        /**
         * B-45 — the headline for a DNS-only failure. It names the anti-sanction resolvers as the thing
         * that stayed silent and says the internet and Google itself may well be healthy, which is what
         * the 2026-10-09 measurement showed (port 53 filtered, TCP 443 open).
         */
        const val DNS_FAILURE_HEADLINE_FA = "سرورهای دی‌ان‌اسِ ضدتحریم پاسخ ندادند؛ اینترنت و خودِ گوگل ممکن است سالم باشند"

        /** B-45 — the action the user can actually take; the settings banner labels its button with this. */
        const val ROUTE_CHANGE_ACTION_FA = "روش عبور را عوض کن"

        /**
         * B-45 — the outage sentence this class used to cause by accident. Reused word for word from
         * the banner in `ReceiptVisionScanner` so both files accuse the same thing, or nothing.
         *
         * Measured truth about who can reach it: **no production caller passes `port443Reachable`
         * today**, so this sentence is currently produced only from tests. The single production call
         * is `AntiSanctionDns.lookup`'s `throw IOException(dnsFailureMessage(dnsIps))` — the one-line
         * form, which takes the `null` default and therefore cannot land in the outage branch. If some
         * caller ever does measure 443 closed, that call site is the place to change; until then treat
         * this constant as reachable from tests only, not as a sentence the app can show.
         */
        const val INTERNET_OUTAGE_CLAIM_FA = "اینترنت یا مسیر اتصال به گوگل در دسترس نیست"

        /**
         * B-45 — builds the failure sentence from the evidence the caller really has.
         *
         * DNS cannot observe the internet, so [port443Reachable] is the HTTPS half of the picture and
         * only `false` — 443 measured closed — may announce an outage. `true` and `null` (open, or never
         * probed) both stop at the port-53 fact: a resolver that did not answer is not proof that the
         * route or Google is gone. The action names the resolver the user can switch to through
         * [DnsMode.SYSTEM] itself, so the sentence and the settings list can never drift apart.
         *
         * As written in this file the default is the only shape production reaches: `lookup` calls this
         * with the one-line form, so the outage branch is currently exercised by tests alone (see
         * [INTERNET_OUTAGE_CLAIM_FA]).
         */
        fun dnsFailureMessage(
            unansweredServerIps: List<String>,
            port443Reachable: Boolean? = null,
        ): String {
            val measured = PORT_53_SILENT_DETAIL_FA + unansweredServerIps.joinToString(", ")
            return if (port443Reachable == false) {
                "$INTERNET_OUTAGE_CLAIM_FA ($measured)"
            } else {
                "$DNS_FAILURE_HEADLINE_FA ($measured) — " +
                    ROUTE_CHANGE_ACTION_FA + " (${DnsMode.SYSTEM.titleFa})"
            }
        }

        /** RFC 1035 4.2.2: a DNS-over-TCP message is its own payload behind a 2-byte length. */
        fun buildTcpFrame(queryBytes: ByteArray): ByteArray {
            val baos = ByteArrayOutputStream()
            val dos = DataOutputStream(baos)

            dos.writeShort(queryBytes.size)
            dos.write(queryBytes)
            dos.flush()
            return baos.toByteArray()
        }

        fun tcpPayloadLength(prefix: ByteArray): Int {
            if (prefix.size < 2) return 0
            return ((prefix[0].toInt() and 0xFF) shl 8) or (prefix[1].toInt() and 0xFF)
        }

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
