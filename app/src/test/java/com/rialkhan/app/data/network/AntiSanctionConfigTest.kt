package com.rialkhan.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASKS.md §6.1 — "آزمون صحت کانفیگ سرورهای DNS شکن، الکترو، ۴۰۳ و کلودفلر" plus the
 * TEST_PLAN.md §3 sanction-classification rules, asserted without a network.
 */
class AntiSanctionConfigTest {

    @Test
    fun shecanUsesThePublishedPair() {
        assertEquals("178.22.122.100", DnsMode.SHECAN.primaryIp)
        assertEquals("185.51.200.2", DnsMode.SHECAN.secondaryIp)
    }

    @Test
    fun electroUsesItsPublishedPair() {
        assertEquals("78.157.42.100", DnsMode.ELECTRO.primaryIp)
        assertEquals("78.157.42.101", DnsMode.ELECTRO.secondaryIp)
    }

    @Test
    fun dns403UsesItsPublishedPair() {
        assertEquals("10.202.10.202", DnsMode.DNS_403.primaryIp)
        assertEquals("10.202.10.102", DnsMode.DNS_403.secondaryIp)
    }

    @Test
    fun cloudflareUsesTheAnycastAddresses() {
        assertEquals("1.1.1.1", DnsMode.CLOUDFLARE.primaryIp)
        assertEquals("1.0.0.2", DnsMode.CLOUDFLARE.secondaryIp)
    }

    @Test
    fun systemModeNeverResolvesThroughABuiltInServer() {
        assertTrue(DnsMode.SYSTEM.getIpsForTesting().isEmpty())
    }

    @Test
    fun customModeFallsBackToTheUserAddressesOnly() {
        val config = DnsConfig(
            mode = DnsMode.CUSTOM,
            customPrimaryIp = " 1.2.3.4 ",
            customSecondaryIp = "",
        )
        assertEquals(listOf("1.2.3.4"), config.getEffectiveIps())
    }

    @Test
    fun everyAntiSanctionProviderExposesTwoServers() {
        val bypassProviders = listOf(
            DnsMode.SHECAN, DnsMode.ELECTRO, DnsMode.DNS_403, DnsMode.RADAR,
            DnsMode.HOST_IRAN, DnsMode.BOGHR, DnsMode.CLOUDFLARE, DnsMode.GOOGLE_DNS,
        )
        bypassProviders.forEach { mode ->
            assertTrue("${mode.name} needs a primary", mode.primaryIp != null)
            assertTrue("${mode.name} needs a secondary", mode.secondaryIp != null)
            assertEquals("${mode.name} should list both", 2, DnsConfig(mode = mode).getEffectiveIps().size)
        }
    }

    @Test
    fun proxyDefaultsMatchTheLocalClientPorts() {
        assertEquals(10808, ProxyType.SOCKS5.defaultPort)
        assertEquals(8080, ProxyType.HTTP.defaultPort)
    }

    @Test
    fun credentialsOnlyCountWhenBothPartsArePresent() {
        assertFalse(DnsConfig(proxyEnabled = true, proxyUser = "u", proxyPass = "").hasProxyCredentials)
        assertTrue(DnsConfig(proxyEnabled = true, proxyUser = "u", proxyPass = "p").hasProxyCredentials)
        assertFalse(DnsConfig(proxyEnabled = false, proxyUser = "u", proxyPass = "p").hasProxyCredentials)
    }

    /** TEST_PLAN.md §3.1 — a real Google geo-block body must be reported as a sanction. */
    @Test
    fun recognisesTheGeoBlockResponses() {
        assertTrue(
            isGeoSanctionResponse(
                """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED"}}"""
            ),
        )
        assertTrue(isGeoSanctionResponse("This service is not available in your country"))
        assertTrue(isGeoSanctionResponse("GEO_BLOCKED: request refused"))
    }

    /** The same 403 for a bad key must NOT be painted as a sanction — that would be a false alarm. */
    @Test
    fun doesNotMistakeAnInvalidKeyForASanction() {
        assertFalse(isGeoSanctionResponse("""{"error":{"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED"}}"""))
        assertFalse(isGeoSanctionResponse(""))
        assertFalse(isGeoSanctionResponse("some unrelated server noise"))
    }

    /** SPEC.md §2.3 — the probe target is the documented model list endpoint. */
    @Test
    fun probesTheDocumentedModelsEndpoint() {
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models", GEMINI_PROBE_ENDPOINT)
    }

    private fun DnsMode.getIpsForTesting(): List<String> =
        DnsConfig(mode = this).getEffectiveIps()
}
