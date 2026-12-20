package com.rialkhan.app.ui.screens

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline Gemma UI wiring guards: the Settings card and the Scan screen chip are composables that
 * cannot be rendered on this host, so their call sites are checked as source text.
 */
class OfflineModelsUiGuardTest {

    @Test
    fun settingsScreenShowsOfflineModelsCardAndItsActions() {
        val code = codeOf(SETTINGS_SCREEN)
        val needles = listOf(
            "\"مدل‌های آفلاین (Gemma)\"",
            "ScanEnginePreference.entries.forEach",
            "viewModel.setScanEnginePreference(pref)",
            "LinearProgressIndicator(",
            "modelSizeGiBFa(model.spec.sizeBytes)",
            "viewModel.requestModelDownload(model.spec.id)",
            "viewModel.cancelModelDownload(model.spec.id)",
            "viewModel.deleteOfflineModel(model.spec.id)",
            "viewModel.setActiveOfflineModel(model.spec.id)",
            "offlineModels.forEach",
            "SETTINGS_TAB_ASSISTANT = 2",
            "viewModel.requestedSettingsTab",
            "viewModel.consumeRequestedSettingsTab()",
            "کدام مدل آفلاین برای گوشی من مناسب است؟",
            "modelSizeGbEn(profile.totalRamBytes)",
            "modelSizeGbEn(profile.availableRamBytes)",
            "modelSizeGbEn(profile.freeStorageBytes)",
            "modelSizeGbEn(profile.totalStorageBytes)",
            "ltrValue = true",
            "LayoutDirection.Ltr",
            "downloadSpeedEn(download.speedBytesPerSecond)",
        )

        for (needle in needles) {
            assertTrue(
                "SettingsScreen no longer contains `$needle`, so the offline models card lost part of its wiring",
                code.contains(needle),
            )
        }
        assertTrue(
            "SettingsScreen must not show the dead HuggingFace/checksum refusal message",
            !code.contains("downloadRefusalReasonFa("),
        )
    }

    @Test
    fun settingsScreenShowsDeviceAdvisorAndPauseResumeControls() {
        val code = codeOf(SETTINGS_SCREEN)
        val needles = listOf(
            "DeviceHardwareAdvisorCard(",
            "viewModel.deviceHardwareProfile",
            "viewModel.modelRecommendation",
            "viewModel.refreshDeviceCapability()",
            "viewModel.pauseModelDownload(model.spec.id)",
            "DownloadStatus.Paused",
            "\"توقف موقت\"",
            "\"ادامه دانلود\"",
            "\"پاک‌کردن فایل ناقص\"",
            "\"پیشنهاد‌شده برای گوشی شما\"",
            "\"بررسی مجدد سخت‌افزار\"",
        )

        for (needle in needles) {
            assertTrue(
                "SettingsScreen no longer contains `$needle`, so the device advisor or pause/resume controls are missing",
                code.contains(needle),
            )
        }
    }

    @Test
    fun settingsScreenOfflineModelActionsUseFlowRow() {
        val code = codeOf(SETTINGS_SCREEN)
        assertTrue(
            "SettingsScreen must wrap the offline action buttons in FlowRow( so they do not squeeze on narrow screens",
            code.contains("FlowRow("),
        )
        assertTrue(
            "SettingsScreen must opt in to ExperimentalLayoutApi for FlowRow",
            code.contains("ExperimentalLayoutApi"),
        )
        val savedActionsBody = functionBody(code, "private fun SavedDownloadActions(")
        assertTrue(
            "SavedDownloadActions must use FlowRow( instead of a plain Row",
            savedActionsBody.contains("FlowRow("),
        )
    }

    @Test
    fun scanScreenShowsActiveEngineChipAndOfflineModelLink() {
        val code = codeOf(SCAN_SCREEN)
        val needles = listOf(
            "viewModel.activeAiMode",
            "viewModel.offlineModels",
            "ScanEngineChip(",
            "\"بینایی ماشین گوگل (آنلاین)\"",
            "\"مدل آفلاین Gemma\"",
            "onOpenOfflineModels",
            "requestSettingsTab(SETTINGS_TAB_ASSISTANT)",
            "VisionUnavailableReason.OfflineModelMissing",
            "\"دانلود مدل آفلاین\"",
        )

        for (needle in needles) {
            assertTrue(
                "ScanScreen no longer contains `$needle`, so the active-engine chip or offline-model link is missing",
                code.contains(needle),
            )
        }
    }

    @Test
    fun scanEngineChipSitsBetweenSubtitleAndOutcome() {
        val lines = codeOf(SCAN_SCREEN).lines()
        val subtitle = lines.indexOfFirst { it.contains(SUBTITLE_FA) }
        val chip = lines.indexOfFirst { it.contains("ScanEngineChip(") }
        val outcome = lines.indexOfFirst { it.contains("visionResult?.let { result ->") }

        assertTrue("ScanScreen no longer shows the scan subtitle", subtitle >= 0)
        assertTrue("ScanScreen no longer calls ScanEngineChip(", chip >= 0)
        assertTrue("ScanScreen no longer composes visionResult?.let { result ->", outcome >= 0)
        assertTrue(
            "ScanEngineChip( must sit after the subtitle and before the outcome; subtitle=$subtitle chip=$chip outcome=$outcome",
            chip > subtitle && chip < outcome,
        )
    }

    @Test
    fun saveButtonStillOwnsFirstOnClickInScanScreen() {
        val code = codeOf(SCAN_SCREEN)
        val firstOnClick = code.indexOf("onClick = {")
        val saveGate = code.indexOf("if (amount.needsConfirmation) return@Button")

        assertTrue("ScanScreen no longer contains an onClick lambda", firstOnClick >= 0)
        assertTrue("ScanScreen no longer contains the save confirmation gate", saveGate >= 0)
        assertTrue(
            "the first onClick = { in ScanScreen must stay on the save button before the confirmation gate; " +
                "firstOnClick=$firstOnClick saveGate=$saveGate",
            firstOnClick < saveGate,
        )
    }

    private fun functionBody(code: String, declarationNeedle: String): String {
        val declaration = code.indexOf(declarationNeedle)
        require(declaration >= 0) { "no function `$declarationNeedle` in SettingsScreen" }
        val open = code.indexOf('{', declaration)
        require(open >= 0) { "no body `{` for `$declarationNeedle`" }
        var depth = 0
        for (index in open until code.length) {
            when (code[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return code.substring(open, index + 1)
                }
            }
        }
        error("unbalanced braces for `$declarationNeedle`")
    }

    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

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

    private companion object {
        const val SETTINGS_SCREEN = "ui/screens/SettingsScreen.kt"
        const val SCAN_SCREEN = "ui/screens/ScanScreen.kt"
        const val SUBTITLE_FA = "رسید را در کادر قرار دهید یا از گالری انتخاب کنید"
    }
}
