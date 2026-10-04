package com.rialkhan.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress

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
}
