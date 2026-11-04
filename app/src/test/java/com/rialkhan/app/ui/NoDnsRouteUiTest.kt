package com.rialkhan.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The anti-sanction DNS resolver choice was removed from the app by order of the owner, and this file
 * holds the removal in place at the source level. No rule here is callable on a JVM — the screens are
 * Composables and the view model is an `AndroidViewModel` over a Room database with no Robolectric jar
 * resolvable on this host ([com.rialkhan.app.ui.viewmodel.GeminiProbeNoKeyGuardTest] records that
 * measurement) — so the production sources are read the same way
 * [ClipboardAndScreenCaptureGuardTest] reads them: with comments dropped, because prose describing a
 * promise is not the promise, and from a resolver that throws when a file is missing, so a check can
 * never pass by reading nothing.
 *
 * The proxy section and the live Gemini health panel stay; only the resolver picker, the manual DNS
 * card, the latency badges and the settings row are held shut.
 */
class NoDnsRouteUiTest {

    /** The network screen must not offer any resolver choice again, in code or in a leftover helper. */
    @Test
    fun theNetworkScreenHasNoResolverPickerLeft() {
        val code = codeOf(NETWORK_SCREEN)

        assertFalse("the network screen still names the resolver enum", code.contains("DnsMode"))
        assertFalse("the network screen still renders the resolver row helper", code.contains("DnsRow"))
        assertFalse("the network screen still asks the view model to pick a resolver",
            code.contains("selectDnsMode"))
        assertFalse("the network screen still asks for the latency sweep",
            code.contains("benchmarkDnsServers"))
        assertFalse("the network screen still collects the latency map",
            code.contains("dnsLatencies"))
        assertFalse("the network screen still carries the manual-resolver card",
            code.contains("customDnsPrimary"))
        assertFalse("the network screen still promises a resolver choice in its own words",
            code.contains("انتخاب سرور دی"))
    }

    /** The screen keeps the pieces that survived the removal — proxy and the live probe. */
    @Test
    fun theNetworkScreenKeepsProxyAndTheLiveProbe() {
        val code = codeOf(NETWORK_SCREEN)

        assertTrue("the proxy section disappeared with the resolver card", code.contains("ProxySection("))
        assertTrue("the live health panel disappeared with the resolver card", code.contains("HealthPanel("))
        assertEquals("exactly one live-probe call may stay on the network screen",
            1, countOf(code, "testActiveGeminiConnection()"))
    }

    /** The settings screen must no longer show the resolver row at all. */
    @Test
    fun theSettingsScreenDropsTheResolverRow() {
        val code = codeOf(SETTINGS_SCREEN)

        assertFalse("the settings screen still shows the resolver row",
            code.contains("روش عبور"))
        assertFalse("the settings screen still reads the resolver preference",
            code.contains("dnsMode"))
    }

    /** The view model must expose no resolver switching or measuring again. */
    @Test
    fun theViewModelHasNoResolverEntryPointsLeft() {
        val code = codeOf(MAIN_VIEW_MODEL)

        assertFalse("the view model still takes a resolver choice", code.contains("selectDnsMode"))
        assertFalse("the view model still takes manual resolver addresses", code.contains("setCustomDns"))
        assertFalse("the view model still measures resolver latency", code.contains("testDnsLatency"))
        assertFalse("the view model still sweeps every resolver", code.contains("benchmarkDnsServers"))
        assertFalse("the view model still publishes the latency map", code.contains("dnsLatencies"))
        assertFalse("the view model still reads the removed preference field", code.contains(".dnsConfig"))
    }

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

    /** A production file with its comment lines dropped, so no case above can be satisfied by prose. */
    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun countOf(haystack: String, needle: String): Int =
        if (haystack.isEmpty() || needle.isEmpty()) 0 else haystack.split(needle).size - 1

    /**
     * One production source file, tried from the module directory a test task runs in and from the
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing. Mirrors ClipboardAndScreenCaptureGuardTest.sourceOf, which is private to it.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    private companion object {
        const val NETWORK_SCREEN = "ui/screens/NetworkSettingsScreen.kt"
        const val SETTINGS_SCREEN = "ui/screens/SettingsScreen.kt"
        const val MAIN_VIEW_MODEL = "ui/viewmodel/MainViewModel.kt"
    }
}
