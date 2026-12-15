package com.rialkhan.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app no longer steers blocked users toward an anti-sanction DNS resolver; it points them at
 * the proxy setting instead. This guard holds the copy rewrite in place at the source level by
 * reading the production files the same way [NoDnsRouteUiTest] reads them: comments dropped,
 * because prose describing a retired promise is not the promise itself, and a resolver that
 * throws when a file is missing, so a check can never pass by reading nothing.
 */
class StaleDnsCopyGuardTest {

    /** None of the retired DNS/resolver phrases may survive in any rewritten production file. */
    @Test
    fun noRewrittenFileKeepsStaleDnsCopy() {
        PRODUCTION_FILES.forEach { relativePath ->
            val code = codeOf(relativePath)
            STALE_PHRASES.forEach { stale ->
                assertFalse(
                    "$relativePath still carries retired copy: $stale",
                    code.contains(stale),
                )
            }
        }
    }

    /** The new copy landed in the settings screen and in the three error-message sources. */
    @Test
    fun theReplacementCopyIsPresent() {
        val settings = codeOf(SETTINGS_SCREEN)
        assertTrue(
            "settings still lacks the Gemini online / Gemma offline preview line",
            settings.contains("\"آنلاین با Gemini، آفلاین با مدل Gemma\""),
        )
        assertTrue(
            "settings still lacks the network and proxy section title",
            settings.contains("\"شبکه و پروکسی\""),
        )
        assertTrue(
            "settings still lacks the advanced network and proxy button label",
            settings.contains("\"تنظیمات پیشرفتهٔ شبکه و پروکسی\""),
        )

        PROXY_GUIDANCE_FILES.forEach { relativePath ->
            val code = codeOf(relativePath)
            assertTrue(
                "$relativePath no longer tells the user to enable the proxy in network settings",
                code.contains("پروکسی را در تنظیمات شبکه فعال کنید"),
            )
        }
    }

    /** The neighboring no-DNS-route invariants stay exactly as NoDnsRouteUiTest left them. */
    @Test
    fun theNoDnsRouteInvariantsRemainIntact() {
        val network = codeOf(NETWORK_SCREEN)
        assertTrue("the proxy section is missing from the network screen", network.contains("ProxySection("))
        assertTrue("the live health panel is missing from the network screen", network.contains("HealthPanel("))
        assertEquals(
            "exactly one live-probe call may stay on the network screen",
            1,
            countOf(network, "testActiveGeminiConnection()"),
        )

        val settings = codeOf(SETTINGS_SCREEN)
        assertFalse("settings still names the removed resolver enum", settings.contains("DnsMode"))
        assertFalse("settings still reads the removed resolver preference", settings.contains("dnsMode"))
        assertFalse("settings still offers a resolver choice", settings.contains("روش عبور"))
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
     * reading nothing. Mirrors NoDnsRouteUiTest.sourceOf.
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
        const val SETTINGS_SCREEN = "ui/screens/SettingsScreen.kt"
        const val NETWORK_SCREEN = "ui/screens/NetworkSettingsScreen.kt"
        const val APP_NETWORK_MANAGER = "data/network/AppNetworkManager.kt"
        const val GEMINI_CLIENT = "data/network/GeminiClient.kt"
        const val RECEIPT_VISION_SCANNER = "domain/vision/ReceiptVisionScanner.kt"
        const val DRIVE_SYNC_MANAGER = "auth/GoogleDriveSyncManager.kt"

        val PRODUCTION_FILES = listOf(
            SETTINGS_SCREEN,
            NETWORK_SCREEN,
            APP_NETWORK_MANAGER,
            GEMINI_CLIENT,
            RECEIPT_VISION_SCANNER,
            DRIVE_SYNC_MANAGER,
        )

        val STALE_PHRASES = listOf(
            "دی‌ان‌اس شکن",
            "الکترو",
            "تنظیمات پیشرفتهٔ شبکه و DNS",
            "سریع، دقیق و بدون اینترنت",
            "سامانهٔ ضدتحریم",
            "سامانه ضدتحریم",
            "سامانهٔ دی‌ان‌اس",
            "دی‌ان‌اس باز است",
        )

        val PROXY_GUIDANCE_FILES = listOf(
            GEMINI_CLIENT,
            RECEIPT_VISION_SCANNER,
            DRIVE_SYNC_MANAGER,
        )
    }
}
