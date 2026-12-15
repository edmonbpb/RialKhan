package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.domain.offline.AiMode
import com.rialkhan.app.domain.offline.AiModeResolver
import com.rialkhan.app.domain.offline.ScanEnginePreference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline Gemma mode wiring: the pure resolver rule, plus the source-text seams of the ViewModel and
 * preferences that a JVM cannot construct directly (no Robolectric on this host).
 */
class OfflineModeWiringTest {

    // ================================================================
    // AiModeResolver
    // ================================================================

    @Test
    fun autoUsesOfflineOnlyWhenAModelIsInstalledAndTheCloudRouteCannotBeUsed() {
        for (activeModelInstalled in listOf(false, true)) {
            for (hasApiKey in listOf(false, true)) {
                for (networkAvailable in listOf(false, true)) {
                    val expected = if (activeModelInstalled && (!hasApiKey || !networkAvailable)) {
                        AiMode.OfflineGemma
                    } else {
                        AiMode.OnlineGemini
                    }
                    val actual = AiModeResolver.resolve(
                        preference = ScanEnginePreference.Auto,
                        activeModelInstalled = activeModelInstalled,
                        hasApiKey = hasApiKey,
                        networkAvailable = networkAvailable,
                    )
                    assertEquals(
                        "Auto($activeModelInstalled, $hasApiKey, $networkAvailable) chose the wrong mode",
                        expected,
                        actual,
                    )
                }
            }
        }
    }

    @Test
    fun explicitModesIgnoreModelKeyAndNetworkInputs() {
        for (activeModelInstalled in listOf(false, true)) {
            for (hasApiKey in listOf(false, true)) {
                for (networkAvailable in listOf(false, true)) {
                    assertEquals(
                        "explicit OfflineGemma must win over every input",
                        AiMode.OfflineGemma,
                        AiModeResolver.resolve(
                            preference = ScanEnginePreference.OfflineGemma,
                            activeModelInstalled = activeModelInstalled,
                            hasApiKey = hasApiKey,
                            networkAvailable = networkAvailable,
                        ),
                    )
                    assertEquals(
                        "explicit OnlineGemini must win over every input",
                        AiMode.OnlineGemini,
                        AiModeResolver.resolve(
                            preference = ScanEnginePreference.OnlineGemini,
                            activeModelInstalled = activeModelInstalled,
                            hasApiKey = hasApiKey,
                            networkAvailable = networkAvailable,
                        ),
                    )
                }
            }
        }
    }

    // ================================================================
    // MainViewModel source guards
    // ================================================================

    @Test
    fun theViewModelBuildsTheLocalClientFromTheInstalledActiveModel() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")

        assertTrue(
            "the ViewModel no longer looks up the installed active model for the local client",
            code.contains("localGemmaRepository.installedActiveModel()"),
        )
        assertTrue(
            "the local client field was dropped or stopped using the repository model file",
            code.contains("localGemmaRepository.modelFile(it)"),
        )
        assertTrue(
            "the local client no longer decodes images with the Android base64 decoder",
            code.contains("base64Decode = ::androidBase64Decode"),
        )
    }

    @Test
    fun theVisionScanPassesTheLocalGatewayOnlyInOfflineMode() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun onVisionImage(")

        assertTrue(
            "the scan no longer selects the local gateway by the resolved mode",
            body.contains("gateway = if (mode == AiMode.OfflineGemma) localGemmaClient else null"),
        )
        assertTrue(
            "the failure branch no longer labels an offline failure as OfflineGemma",
            body.contains("if (mode == AiMode.OfflineGemma) ReadingEngine.OfflineGemma else ReadingEngine.GeminiVision"),
        )
    }

    @Test
    fun theChatTurnRoutesThroughTheLocalClientWhenOfflineAndAllowsTheVoiceRow() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "private suspend fun runChatTurn(")

        assertTrue(
            "the chat turn never calls the local Gemma client",
            body.contains("localGemmaClient.generateResponse("),
        )
        assertTrue(
            "the chat gate no longer receives the resolved offline readiness",
            body.contains("offlineReady = mode == AiMode.OfflineGemma"),
        )
    }

    @Test
    fun theLocalClientIsClosedInsideOnCleared() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "override fun onCleared()")

        assertTrue(
            "onCleared no longer closes the local Gemma client",
            body.contains("localGemmaClient.close()"),
        )
    }

    @Test
    fun setScanEnginePreferencePersistsThePreferenceName() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun setScanEnginePreference(")

        assertTrue(
            "setScanEnginePreference no longer writes scanEnginePreference",
            body.contains("scanEnginePreference = preference.name"),
        )
    }

    // ================================================================
    // ThemePreferencesManager source guards
    // ================================================================

    @Test
    fun themePreferencesReadAndWriteTheScanEngineKey() {
        val code = codeOf("util/ThemePreferencesManager.kt")

        assertTrue(
            "the scan engine preference key constant was dropped",
            code.contains("KEY_SCAN_ENGINE = \"scan_engine_preference\""),
        )
        assertTrue(
            "the scan engine preference is no longer read through enumOrDefault",
            code.contains("enumOrDefault(KEY_SCAN_ENGINE, ScanEnginePreference.Auto)"),
        )
        assertTrue(
            "the scan engine preference is no longer written through putString",
            code.contains("putString(KEY_SCAN_ENGINE, prefs.scanEnginePreference)"),
        )
    }

    // ================================================================
    // Helpers
    // ================================================================

    /**
     * A source file with its comment lines dropped, so a promise cannot be satisfied by prose.
     */
    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the " +
                "first match could be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
