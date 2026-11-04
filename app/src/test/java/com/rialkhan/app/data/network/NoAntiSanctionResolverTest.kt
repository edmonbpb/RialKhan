package com.rialkhan.app.data.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 3 — the anti-sanction DNS resolvers are gone, and this file keeps them gone.
 *
 * The owner's instruction of 2026-11-05 was to delete the methods entirely, and the measurement that
 * made it urgent was on his own handset with a working Germany tunnel already up: the app still
 * failed, because our own client overrode the name resolution the tunnel had just fixed. So the fix
 * is the deletion, and what this guard holds shut is the deletion itself — the client must ask the
 * operating system, and the two files that carried the resolvers must not come back.
 *
 * Nothing here is callable on a JVM: [AppNetworkManager] builds an OkHttp client, and a resolver only
 * fails on a real network. So the rule is read off the production source the way
 * [com.rialkhan.app.ui.ClipboardAndScreenCaptureGuardTest] reads its rules — sliced from the one file
 * that owns it, with comment lines dropped first, because prose that describes a promise is not the
 * promise. A path that resolves to nothing throws rather than passing, so a source check cannot be
 * satisfied by reading nothing.
 *
 * The in-app proxy is a different mechanism and the owner did not reject it, so the last case pins
 * that half still wired: a deletion this broad is as easy to overdo as to underdo.
 */
class NoAntiSanctionResolverTest {

    /**
     * The whole point of the wave: the client no longer installs a resolver of its own, so OkHttp
     * falls back to the system's name resolution — which is what a working tunnel already provides.
     *
     * The needle is the builder call `.dns(`, and the case asserts it is absent from the code rather
     * than merely absent from the file, because the file now carries a comment explaining why the
     * call was removed. The builder itself is counted first: if `buildClient` were deleted, or its
     * builder renamed, the absence below would become true for the wrong reason and this case would
     * have to go red instead of green.
     */
    @Test
    fun theClientLeavesNameResolutionToTheOperatingSystem() {
        val raw = sourceOf(NETWORK_MANAGER).readText()
        val code = codeOnly(raw)

        assertEquals(
            "the client must still be built in exactly one place, or the absence below judges nothing",
            1,
            countOf(code, CLIENT_BUILDER),
        )
        assertFalse(
            "the client must not install a resolver of its own again: a resolver that overrode the " +
                "tunnel is what made the app fail on a working connection",
            code.contains(RESOLVER_NEEDLE),
        )
        assertFalse(
            "the resolver type itself must not be referenced anywhere in the client",
            code.contains(RESOLVER_TYPE),
        )
        assertFalse(
            "the per-mode latency measurement was only ever a DNS measurement, so it stays deleted",
            code.contains(LATENCY_PROBE),
        )
        assertFalse(
            "and its result type with it",
            code.contains(LATENCY_RESULT),
        )
    }

    /**
     * The two deleted files stay deleted.
     *
     * Checked on disk rather than by reading them, because a deleted file has no source left to
     * slice. The old config type is included because this wave renamed it rather than aliasing it: a
     * `DnsConfig` kept "for compatibility" would leave the whole DNS-mode API reachable under a new
     * name, which is the shape the contract refused.
     */
    @Test
    fun theResolverAndItsConfigFilesAreGoneFromDisk() {
        val absent = candidates(RESOLVER_FILE) + candidates(CONFIG_FILE)
        val stillThere = absent.filter(File::isFile)
        assertEquals(
            "these production files were deleted on the owner's instruction and must not come back: " +
                stillThere.joinToString { it.path },
            emptyList<File>(),
            stillThere,
        )
    }

    /**
     * The proxy half survives the deletion.
     *
     * The owner rejected the DNS resolvers, not the proxy: the settings screen still offers HTTP and
     * SOCKS5 with host, port and credentials. Each needle is a distinct part of that wiring, so this
     * case goes red if the sweep that removed the resolver also removes the proxy, or if the proxy
     * call sites quietly drift onto a config type that no longer exists.
     */
    @Test
    fun theProxyHalfOfTheSameClientIsStillWired() {
        val raw = sourceOf(NETWORK_MANAGER).readText()
        val code = codeOnly(raw)

        assertEquals("the proxy is installed in exactly one place", 1, countOf(code, PROXY_INSTALL))
        assertEquals(
            "the address it installs comes from the saved config",
            1,
            countOf(code, PROXY_ADDRESS),
        )
        assertEquals(
            "an HTTP proxy authenticates, a SOCKS5 one deliberately does not, so the authenticator " +
                "call must still be there to be guarded by that choice",
            1,
            countOf(code, PROXY_AUTHENTICATOR),
        )
        assertEquals("the credential is built by the OkHttp helper, once", 1, countOf(code, PROXY_CREDENTIAL))
        assertEquals("SOCKS5 maps onto the JDK SOCKS proxy type", 1, countOf(code, SOCKS_MAPPING))
        assertEquals("HTTP maps onto the JDK HTTP proxy type", 1, countOf(code, HTTP_MAPPING))

        assertTrue(
            "the client is configured by the renamed proxy-only config type",
            code.contains(CONFIG_TYPE + "("),
        )
        assertEquals(
            "the config type is the one this wave introduced, defined exactly once",
            1,
            countOf(codeOnly(sourceOf(NETWORK_CONFIG).readText()), "data class " + CONFIG_TYPE),
        )
        assertFalse(
            "and the proxy-only config type carries no resolver fields",
            codeOnly(sourceOf(NETWORK_CONFIG).readText()).contains(RESOLVER_FIELD),
        )
    }

    /**
     * The detector above must actually be able to see a resolver, and must not be able to invent one.
     *
     * This is the deliberate-break half of the file: the main case asserts an absence, so a broken
     * needle or a broken comment-strip would make that absence true forever and keep the wave "green"
     * while a resolver went back into the client. Here the same two functions are run on two samples
     * whose answer is known — a call in code must be reported, a call inside a comment must not — so
     * weakening either function reddens this case instead of silencing the real guard.
     */
    @Test
    fun theResolverDetectorSeesACallInCodeAndIgnoresOneInProse() {
        val codeSample = CLIENT_BUILDER + "\n        " + RESOLVER_NEEDLE + "someResolver)\n"
        assertTrue(
            "the detector is blind: a resolver written as code is not reported, so the real guard " +
                "above would pass whatever anyone installs",
            codeOnly(codeSample).contains(RESOLVER_NEEDLE),
        )

        val proseSample = "// " + RESOLVER_NEEDLE + "someResolver) is only a remark\n" +
            "/* " + RESOLVER_NEEDLE + "another) is only a block remark\n" +
            " * " + RESOLVER_NEEDLE + "third) is only a doc remark\n"
        assertFalse(
            "the detector reports prose: a comment explaining the deletion would be mistaken for a " +
                "resolver being installed",
            codeOnly(proseSample).contains(RESOLVER_NEEDLE),
        )

        assertEquals(
            "the sample above is only a sample: the production client keeps having no resolver call",
            0,
            countOf(codeOnly(sourceOf(NETWORK_MANAGER).readText()), RESOLVER_NEEDLE),
        )
    }

    /** A production file stripped of its comment lines, so no case here can be satisfied by prose. */
    private fun codeOnly(source: String): String = source.lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun countOf(haystack: String, needle: String): Int =
        if (haystack.isEmpty() || needle.isEmpty()) 0 else haystack.split(needle).size - 1

    /**
     * The candidate paths of one production source file: the module directory an IDE or Gradle test
     * task runs in, then the repository root. Resolved rather than assumed, because a check against a
     * path that exists nowhere is a check that always passes.
     */
    private fun candidates(relativePath: String): List<File> = listOf(
        File("src/main/java/com/rialkhan/app/data/network/$relativePath"),
        File("app/src/main/java/com/rialkhan/app/data/network/$relativePath"),
    )

    private fun sourceOf(relativePath: String): File =
        candidates(relativePath).firstOrNull(File::isFile)
            ?: throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                    "pass by reading nothing",
            )

    private companion object {
        const val NETWORK_MANAGER = "AppNetworkManager.kt"
        const val NETWORK_CONFIG = "NetworkConfig.kt"

        /** The two deleted files, named by the path this wave removed them from. */
        const val RESOLVER_FILE = "AntiSanctionDns.kt"
        const val CONFIG_FILE = "DnsConfig.kt"

        /** The resolver API, in the shapes it would return in. */
        const val RESOLVER_NEEDLE = ".dns("
        const val RESOLVER_TYPE = "AntiSanctionDns"
        const val RESOLVER_FIELD = "mode: Dns"
        const val LATENCY_PROBE = "testDnsLatency"
        const val LATENCY_RESULT = "DnsLatencyResult"
        const val CLIENT_BUILDER = "OkHttpClient.Builder()"

        /** The proxy wiring that has to survive the sweep. */
        const val PROXY_INSTALL = "builder.proxy(proxy)"
        const val PROXY_ADDRESS = "InetSocketAddress(networkConfig.proxyHost, networkConfig.proxyPort)"
        const val PROXY_AUTHENTICATOR = "builder.proxyAuthenticator"
        const val PROXY_CREDENTIAL = "Credentials.basic(networkConfig.proxyUser, networkConfig.proxyPass)"
        const val SOCKS_MAPPING = "ProxyType.SOCKS5 -> Proxy.Type.SOCKS"
        const val HTTP_MAPPING = "ProxyType.HTTP -> Proxy.Type.HTTP"
        const val CONFIG_TYPE = "NetworkConfig"
    }
}
