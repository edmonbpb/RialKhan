package com.rialkhan.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class AntiSanctionDnsTest {

    @Test
    fun testBuildDnsQuery_createsValidPacket() {
        val hostname = "google.com"
        val queryId = 0x1234
        val bytes = AntiSanctionDns.buildDnsQuery(hostname, queryId)

        assertTrue(bytes.size > 12)
        // Check ID
        assertEquals(0x12.toByte(), bytes[0])
        assertEquals(0x34.toByte(), bytes[1])
        // Flags (0x0100)
        assertEquals(0x01.toByte(), bytes[2])
        assertEquals(0x00.toByte(), bytes[3])
        // QDCOUNT (1)
        assertEquals(0x00.toByte(), bytes[4])
        assertEquals(0x01.toByte(), bytes[5])
    }

    @Test
    fun testParseDnsResponse_parsesARecordCorrectly() {
        val queryId = 0xABCD
        val hostname = "test.domain"

        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        // Header: ID (ABCD), Flags: 0x8180 (Standard query response, No error), QDCOUNT: 1, ANCOUNT: 1, NS: 0, AR: 0
        dos.writeShort(queryId)
        dos.writeShort(0x8180)
        dos.writeShort(1)
        dos.writeShort(1)
        dos.writeShort(0)
        dos.writeShort(0)

        // Question: test.domain
        for (part in hostname.split(".")) {
            val b = part.toByteArray()
            dos.writeByte(b.size)
            dos.write(b)
        }
        dos.writeByte(0)
        dos.writeShort(1) // QTYPE: A
        dos.writeShort(1) // QCLASS: IN

        // Answer: Pointer to name (0xC00C), Type: A (1), Class: IN (1), TTL: 300 (4 bytes), RDLength: 4, IP: 172.65.90.20
        dos.writeShort(0xC00C)
        dos.writeShort(1)
        dos.writeShort(1)
        dos.writeInt(300)
        dos.writeShort(4)
        dos.writeByte(172)
        dos.writeByte(65)
        dos.writeByte(90)
        dos.writeByte(20)

        dos.flush()
        val packetData = baos.toByteArray()

        val parsed = AntiSanctionDns.parseDnsResponse(packetData, packetData.size, queryId, hostname)
        assertEquals(1, parsed.size)
        assertEquals("172.65.90.20", parsed[0].hostAddress)
    }

    @Test
    fun testDnsConfig_effectiveIps() {
        val shecanConfig = DnsConfig(mode = DnsMode.SHECAN)
        assertEquals(listOf("178.22.122.100", "185.51.200.2"), shecanConfig.getEffectiveIps())

        val systemConfig = DnsConfig(mode = DnsMode.SYSTEM)
        assertTrue(systemConfig.getEffectiveIps().isEmpty())

        val customConfig = DnsConfig(
            mode = DnsMode.CUSTOM,
            customPrimaryIp = "1.1.1.1",
            customSecondaryIp = "8.8.8.8"
        )
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), customConfig.getEffectiveIps())
    }

    @Test
    fun testCacheTtl_isTheTenMinuteSpecValue() {
        // The in-memory resolver cache must expire after ten minutes.
        assertEquals(600_000L, AntiSanctionDns.CACHE_TTL_MS)
        assertEquals(10 * 60 * 1000L, AntiSanctionDns.CACHE_TTL_MS)
    }

    @Test
    fun testBuildTcpFrame_prefixesTheQueryWithATwoByteBigEndianLength() {
        val query = AntiSanctionDns.buildDnsQuery("google.com", 0x1234)
        val frame = AntiSanctionDns.buildTcpFrame(query)

        assertEquals(query.size + 2, frame.size)
        assertEquals(0x00.toByte(), frame[0])
        assertEquals(query.size.toByte(), frame[1])
        assertEquals(query.size, AntiSanctionDns.tcpPayloadLength(frame.copyOfRange(0, 2)))
        // The DNS message itself is byte-for-byte the one the UDP path sends.
        assertTrue(query.contentEquals(frame.copyOfRange(2, frame.size)))
    }

    @Test
    fun testBuildTcpFrame_lengthPrefixKeepsItsHighByteAbove255() {
        val hostname = List(30) { "examplecom" }.joinToString(".") + ".tld"
        val query = AntiSanctionDns.buildDnsQuery(hostname, 0x7ABC)
        val frame = AntiSanctionDns.buildTcpFrame(query)

        assertTrue("payload must exceed 0xFF to exercise the high length byte", query.size > 0xFF)
        assertEquals(query.size, AntiSanctionDns.tcpPayloadLength(frame.copyOfRange(0, 2)))
    }

    @Test
    fun testLookup_triesUdpThenTcpOnEveryServerAndFailsHonestly() {
        val dns = FakeTransportDns(
            config = DnsConfig(mode = DnsMode.SHECAN),
            udp = { throw SocketTimeoutException("udp 53 dropped") },
            tcp = { emptyList() }
        )

        try {
            dns.lookup("google.com")
            fail("A total failure of the custom servers must not resolve silently")
        } catch (expected: IOException) {
            // UnknownHostException is what the OS resolver throws, and it is an IOException too,
            // so the exception type is the proof that the blocked system resolver stayed unused.
            assertTrue(
                "the poisoned system resolver must never be reached",
                expected !is UnknownHostException
            )
            val message = expected.message ?: ""
            assertTrue(message.contains("178.22.122.100"))
            assertTrue(message.contains("185.51.200.2"))
            assertTrue("the user-facing reason stays Persian", message.any { it.code in 0x0600..0x06FF })
        }

        assertEquals(
            listOf(
                "UDP:178.22.122.100",
                "TCP:178.22.122.100",
                "UDP:185.51.200.2",
                "TCP:185.51.200.2"
            ),
            dns.attempts
        )
    }

    @Test
    fun testLookup_switchesToTcpOnTheSameServerWhenUdpIsBlocked() {
        val answer = listOf(
            InetAddress.getByAddress("google.com", byteArrayOf(142.toByte(), 251.toByte(), 171.toByte(), 110.toByte()))
        )
        val dns = FakeTransportDns(
            config = DnsConfig(mode = DnsMode.SHECAN),
            udp = { throw IOException("udp 53 blocked by the carrier") },
            tcp = { answer }
        )

        assertEquals(answer, dns.lookup("google.com"))
        assertEquals(listOf("UDP:178.22.122.100", "TCP:178.22.122.100"), dns.attempts)

        // The TCP answer is cached, so the next lookup opens no new query at all.
        assertEquals(answer, dns.lookup("google.com"))
        assertEquals(2, dns.attempts.size)
    }

    @Test
    fun testLookup_keepsUdpAsTheFirstTransportWhenItWorks() {
        val answer = listOf(
            InetAddress.getByAddress("google.com", byteArrayOf(142.toByte(), 251.toByte(), 171.toByte(), 110.toByte()))
        )
        val dns = FakeTransportDns(
            config = DnsConfig(mode = DnsMode.CLOUDFLARE),
            udp = { answer },
            tcp = { throw AssertionError("TCP must stay unused while UDP answers") }
        )

        assertEquals(answer, dns.lookup("google.com"))
        assertEquals(listOf("UDP:1.1.1.1"), dns.attempts)
    }

    /**
     * Hand-written double for the two transports: it records every (transport, server) pair in call
     * order and opens no socket, so the whole class is provable offline on a plain JVM.
     */
    private class FakeTransportDns(
        config: DnsConfig,
        private val udp: (String) -> List<InetAddress>,
        private val tcp: (String) -> List<InetAddress>
    ) : AntiSanctionDns(config) {

        val attempts = mutableListOf<String>()

        override fun queryUdpDns(hostname: String, dnsServerIp: String, timeoutMs: Int): List<InetAddress> {
            attempts.add("UDP:$dnsServerIp")
            return udp(dnsServerIp)
        }

        override fun queryTcpDns(hostname: String, dnsServerIp: String, timeoutMs: Int): List<InetAddress> {
            attempts.add("TCP:$dnsServerIp")
            return tcp(dnsServerIp)
        }
    }
}
