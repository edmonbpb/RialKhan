package com.rialkhan.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionUnavailableReason
import org.junit.Test
import kotlinx.coroutines.runBlocking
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
     * The settings screen and the app have to measure the same network, and the resolver answers on
     * UDP first and TCP second on the very same server. A latency probe that asked UDP alone called
     * a working resolver failed on exactly the carrier network this resolver is written for — a
     * firewall that drops UDP 53 while letting TCP 53 through — so the screen and the app disagreed
     * about one network. The same `FakeTransportDns` the lookup cases above use is injected into
     * `AppNetworkManager`, so this opens no socket and proves both the success verdict and the order.
     */
    @Test
    fun theLatencyMeasurementFallsBackToTcpOnTheSameServerWhenUdpIsBlocked() = runBlocking {
        val answer = listOf(
            InetAddress.getByAddress("google.com", byteArrayOf(142.toByte(), 251.toByte(), 171.toByte(), 110.toByte()))
        )
        val dns = FakeTransportDns(
            config = DnsConfig(mode = DnsMode.SHECAN),
            udp = { throw SocketTimeoutException("udp 53 dropped by the carrier") },
            tcp = { answer }
        )
        val manager = AppNetworkManager(DnsConfig(mode = DnsMode.SHECAN), antiSanctionDns = dns)

        val result = manager.testDnsLatency(DnsMode.SHECAN)

        assertTrue("a resolver that answers on TCP 53 works, so the screen must say so", result.isSuccess)
        assertEquals(DnsMode.SHECAN, result.mode)
        assertEquals("142.251.171.110", result.resolvedIp)
        assertEquals(
            "UDP first, then TCP on the very same server, exactly as lookup takes them",
            listOf("UDP:178.22.122.100", "TCP:178.22.122.100"),
            dns.attempts,
        )
    }

    /**
     * B-45 — the measured network of 2026-10-09, inside the LDPlayer Android 14 image: UDP and TCP on
     * port 53 both timed out for the two Shecan resolvers, while ICMP to those same resolvers answered
     * in 428 ms and 443 ms, TCP 443 to 172.217.116.4 (generativelanguage.googleapis.com) opened, and
     * the live probe answered in 59 ms once the setting moved to the system default. The banner the
     * user got accused the internet and Google, neither of which the measurement had touched.
     *
     * Every Persian literal below is either a codepoint escape or read from the production constant it
     * pins, so this file stays pure ASCII and an assertion states the words themselves rather than a shape
     * on screen (Write/Edit corrupt Persian silently; tools/rtl_integrity.py gates the result). Both
     * directions are asserted: what must appear, and the known-bad claim that must not.
     */
    @Test
    fun aPort53TimeoutWithPort443OpenNamesThePortAndNotTheInternet() {
        val message = AntiSanctionDns.dnsFailureMessage(
            unansweredServerIps = listOf("178.22.122.100", "185.51.200.2"),
            port443Reachable = true,
        )

        assertTrue(
            "the sentence must name the transport that actually failed, got: $message",
            message.contains(PORT_53_SILENCE_CLAIM_FA)
        )
        assertTrue(
            "the sentence must say the anti-sanction resolvers are what stayed silent, got: $message",
            message.contains(RESOLVERS_SILENT_HEADLINE_FA)
        )
        assertTrue(
            "both silent servers must be listed, or the user has nothing to act on: $message",
            message.contains("178.22.122.100") && message.contains("185.51.200.2")
        )
        assertTrue(
            "the alternative the user can switch to must be named by its own settings label: $message",
            message.contains(DnsMode.SYSTEM.titleFa)
        )
        assertFalse(
            "a DNS-only failure with 443 open must never be reported as an internet outage: $message",
            message.contains(INTERNET_OR_GOOGLE_UNAVAILABLE_FA)
        )
    }

    /**
     * B-45 — nobody probed HTTPS is not the same as HTTPS failed. This is the shape `lookup()` is in
     * when it throws, so the default must be the honest one.
     */
    @Test
    fun anUnmeasuredPort443IsStillNotAnInternetOutage() {
        val message = AntiSanctionDns.dnsFailureMessage(listOf("178.22.122.100"))

        assertFalse(
            "an unmeasured route may not be claimed dead: $message",
            message.contains(INTERNET_OR_GOOGLE_UNAVAILABLE_FA)
        )
        assertTrue(
            "the port-53 fact is the only thing this class ever saw: $message",
            message.contains(PORT_53_SILENCE_CLAIM_FA)
        )
    }

    /**
     * B-45 — the gate is evidence, not a banned word: with 443 measured closed as well, the outage
     * sentence is what the user should see, and the row's closing condition is satisfied.
     */
    @Test
    fun theOutageClaimIsAllowedOnlyAfterPort443WasMeasuredClosed() {
        val message = AntiSanctionDns.dnsFailureMessage(
            unansweredServerIps = listOf("178.22.122.100", "185.51.200.2"),
            port443Reachable = false,
        )

        assertTrue(
            "with both 53 and 443 measured closed the outage is honest and must be said: $message",
            message.contains(INTERNET_OR_GOOGLE_UNAVAILABLE_FA)
        )
        assertTrue(
            "and it must still carry the port-53 evidence it is concluding from: $message",
            message.contains(PORT_53_SILENCE_CLAIM_FA)
        )
    }

    /**
     * B-45 — the outage branch of this class quotes the sentence the scan banner shows, and the commit
     * that added it claimed the two "accuse the same thing, or nothing". Nothing enforced that, so the
     * copy could drift into two different accusations. This pins them together: reword either side and
     * this reddens. Named break: change `INTERNET_OUTAGE_CLAIM_FA` alone.
     */
    @Test
    fun theOutageSentenceThisClassCanEmitIsTheVerySentenceTheScanBannerUses() {
        val bannerSentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA
            .getValue(VisionUnavailableReason.NoConnectivity)
            .substringBefore("\u061b")

        assertEquals(
            "the DNS class must not carry its own wording of the internet accusation, or a user can be " +
                "told two different things about the same failure",
            bannerSentence,
            AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA,
        )
        assertEquals(
            "and the needle this file asserts against has to be the same string, not a shape remembered " +
                "from a screen",
            INTERNET_OR_GOOGLE_UNAVAILABLE_FA,
            AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA,
        )
    }

    /**
     * B-45 — same thing through the real path, not just the builder: two silent resolvers must throw
     * the port-53 sentence, and still must not reach the system resolver.
     */
    @Test
    fun lookupWithTwoSilentResolversThrowsThePort53SentenceInsteadOfAnOutage() {
        val dns = FakeTransportDns(
            config = DnsConfig(mode = DnsMode.SHECAN),
            udp = { throw SocketTimeoutException("udp 53 timeout") },
            tcp = { throw SocketTimeoutException("tcp 53 timeout") }
        )

        val message = try {
            dns.lookup("generativelanguage.googleapis.com")
            fail("both resolvers stayed silent, so nothing may resolve")
            ""
        } catch (expected: IOException) {
            expected.message ?: ""
        }

        assertTrue("the thrown sentence names port 53: $message", message.contains(PORT_53_SILENCE_CLAIM_FA))
        assertTrue(
            "the thrown sentence keeps the anti-sanction framing, not a blame game: $message",
            message.contains(RESOLVERS_SILENT_HEADLINE_FA)
        )
        assertFalse(
            "the thrown sentence must not announce an internet outage: $message",
            message.contains(INTERNET_OR_GOOGLE_UNAVAILABLE_FA)
        )
        assertEquals(
            "a DNS-only failure still must not touch the system resolver",
            listOf("UDP:178.22.122.100", "TCP:178.22.122.100", "UDP:185.51.200.2", "TCP:185.51.200.2"),
            dns.attempts
        )
    }

    /**
     * B-45 — the port-53 sentence is the only fact this class is allowed to assert, so it has to
     * name the port that stayed silent and must not accuse the internet: the 2026-10-09 measurement
     * had TCP 443 open. Both directions are pinned against production's own constant, so rewording
     * either half — dropping the port, or bringing the accusation back — turns this red instead of
     * quietly moving the needle along with the wording.
     */
    @Test
    fun thePort53SilenceClaimNamesPort53AndDoesNotAccuseTheInternet() {
        val claim = AntiSanctionDns.PORT_53_SILENT_DETAIL_FA

        assertTrue(
            "the claim must name the port that stayed silent, got: $claim",
            claim.contains(PORT_53_DIGITS_FA),
        )
        assertFalse(
            "a port-53-only failure may not be accused of being an internet failure, got: $claim",
            claim.contains(THE_INTERNET_FA),
        )
    }

    /**
     * The contract that keeps the copy above honest in both directions: production's own builder
     * emits its own constant, and the needle this file asserts against is that same string. Reword
     * production and this reddens; retype the needle away from production and this reddens too.
     */
    @Test
    fun thePort53SilenceClaimIsTheStringTheFactoryReturns() {
        val message = AntiSanctionDns.dnsFailureMessage(listOf("178.22.122.100"))

        assertTrue(
            "the sentence production builds must carry its own port-53 claim, got: $message",
            message.contains(AntiSanctionDns.PORT_53_SILENT_DETAIL_FA),
        )
        assertEquals(
            "and the needle this file asserts against has to be that very sentence, not a shape " +
                "remembered from a screen",
            AntiSanctionDns.PORT_53_SILENT_DETAIL_FA,
            PORT_53_SILENCE_CLAIM_FA,
        )
    }

    private companion object {
        /**
         * The silence claim, written out here as codepoints instead of referenced from
         * [AntiSanctionDns.PORT_53_SILENT_DETAIL_FA]. A needle defined by reference cannot fail when
         * the production wording drifts — it moves to the new wording with it and certifies the
         * change as correct — so it is copied here, and
         * `thePort53SilenceClaimNamesPort53AndDoesNotAccuseTheInternet` plus the contract assertion
         * in `thePort53SilenceClaimIsTheStringTheFactoryReturns` hold the two sides together.
         */
        const val PORT_53_SILENCE_CLAIM_FA =
            "\u0647\u06cc\u0686\u200c\u06a9\u062f\u0627\u0645 \u0627\u0632 \u0633\u0631\u0648\u0631\u0647\u0627\u06cc " +
                "\u062f\u06cc\u200c\u0627\u0646\u200c\u0627\u0633 \u067e\u0627\u0633\u062e \u0646\u062f\u0627\u062f\u0646\u062f " +
                "(UDP \u0648 TCP \u067e\u0648\u0631\u062a \u06f5\u06f3): "

        /** The port number the silence claim has to name, as the Persian digits production writes. */
        const val PORT_53_DIGITS_FA = "\u06f5\u06f3"

        /** "the internet" — the accusation this claim must never make on a port-53-only measurement. */
        const val THE_INTERNET_FA = "\u0627\u06cc\u0646\u062a\u0631\u0646\u062a"

        /** The register's own sentence for a resolvers-only failure, including the exoneration clause. */
        const val RESOLVERS_SILENT_HEADLINE_FA = "\u0633\u0631\u0648\u0631\u0647\u0627\u06cc \u062f\u06cc\u200c\u0627\u0646\u200c\u0627\u0633\u0650 \u0636\u062f\u062a\u062d\u0631\u06cc\u0645 \u067e\u0627\u0633\u062e \u0646\u062f\u0627\u062f\u0646\u062f\u061b \u0627\u06cc\u0646\u062a\u0631\u0646\u062a \u0648 \u062e\u0648\u062f\u0650 \u06af\u0648\u06af\u0644 \u0645\u0645\u06a9\u0646 \u0627\u0633\u062a \u0633\u0627\u0644\u0645 \u0628\u0627\u0634\u0646\u062f"

        /** The banner claim that was false on the measured network (ReceiptVisionScanner, NoConnectivity). */
        const val INTERNET_OR_GOOGLE_UNAVAILABLE_FA = "\u0627\u06cc\u0646\u062a\u0631\u0646\u062a \u06cc\u0627 \u0645\u0633\u06cc\u0631 \u0627\u062a\u0635\u0627\u0644 \u0628\u0647 \u06af\u0648\u06af\u0644 \u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a"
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
