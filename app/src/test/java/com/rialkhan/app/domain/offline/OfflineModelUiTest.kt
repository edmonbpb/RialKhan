package com.rialkhan.app.domain.offline

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM-pure tests for the offline model UI projection plus a source guard on the shared-prefs sync
 * that lets the download worker publish into the ViewModel's preferences instance.
 */
class OfflineModelUiTest {

    @Test
    fun buildOfflineModelsUiShowsOnlyDownloadableOrInstalledModels() {
        val specs = GemmaModelCatalog.ALL
        val ui = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = emptyList(),
            advisories = emptyMap(),
            downloads = emptyMap(),
        )

        assertEquals(
            listOf(GemmaModelCatalog.ID_GEMMA4_E2B, GemmaModelCatalog.ID_GEMMA4_E4B),
            ui.map { it.spec.id },
        )
        assertTrue(ui.none { it.spec.id == GemmaModelCatalog.ID_GEMMA3N_E2B })
        assertTrue(ui.none { it.spec.id == GemmaModelCatalog.ID_GEMMA3N_E4B })
        assertTrue(ui.none { it.installed })
        assertTrue(ui.none { it.active })
        assertTrue(ui.none { it.spec.isDirectlyDownloadable && it.download != null })

        val withInstalledGated = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = listOf(GemmaModelCatalog.ID_GEMMA3N_E2B),
            advisories = emptyMap(),
            downloads = emptyMap(),
        )
        val gatedUi = withInstalledGated.first { it.spec.id == GemmaModelCatalog.ID_GEMMA3N_E2B }
        assertTrue(gatedUi.installed)
        assertTrue(withInstalledGated.none { it.spec.id == GemmaModelCatalog.ID_GEMMA3N_E4B })
    }

    @Test
    fun buildOfflineModelsUiFlagsInstalledAndActiveAndActiveRequiresInstalled() {
        val specs = GemmaModelCatalog.ALL
        val e2b = GemmaModelCatalog.ID_GEMMA4_E2B
        val e4b = GemmaModelCatalog.ID_GEMMA4_E4B

        val installedOnly = buildOfflineModelsUi(
            specs = specs,
            activeModelId = e2b,
            installedIds = listOf(e2b),
            advisories = emptyMap(),
            downloads = emptyMap(),
        )
        val e2bUi = installedOnly.first { it.spec.id == e2b }
        assertTrue(e2bUi.installed)
        assertTrue(e2bUi.active)
        assertTrue(installedOnly.filter { it.spec.id != e2b }.none { it.installed || it.active })

        val activeNotInstalled = buildOfflineModelsUi(
            specs = specs,
            activeModelId = e4b,
            installedIds = listOf(e2b),
            advisories = emptyMap(),
            downloads = emptyMap(),
        )
        val e4bUi = activeNotInstalled.first { it.spec.id == e4b }
        assertFalse(e4bUi.installed)
        assertFalse("active must require installed", e4bUi.active)
    }

    @Test
    fun buildOfflineModelsUiOmitsDownloadSnapshotForInstalledModels() {
        val specs = GemmaModelCatalog.ALL
        val e2b = GemmaModelCatalog.ID_GEMMA4_E2B
        val e4b = GemmaModelCatalog.ID_GEMMA4_E4B
        val snapshot = DownloadProgressSnapshot(
            running = true,
            percent = 42,
            bytesDownloaded = 42L,
            totalBytes = 100L,
            errorFa = null,
        )

        val ui = buildOfflineModelsUi(
            specs = specs,
            activeModelId = e2b,
            installedIds = listOf(e2b),
            advisories = emptyMap(),
            downloads = mapOf(e2b to snapshot, e4b to snapshot),
        )

        assertNull(ui.first { it.spec.id == e2b }.download)
        assertEquals(snapshot, ui.first { it.spec.id == e4b }.download)
    }

    @Test
    fun buildOfflineModelsUiPassesAdvisoryThroughWithRecommendedFallback() {
        val specs = GemmaModelCatalog.ALL
        val e2b = GemmaModelCatalog.ID_GEMMA4_E2B
        val e4b = GemmaModelCatalog.ID_GEMMA4_E4B

        val ui = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = emptyList(),
            advisories = mapOf(
                e2b to DeviceAdvisory.TightRamWarning,
                e4b to DeviceAdvisory.InsufficientDiskSpace,
            ),
            downloads = emptyMap(),
        )

        assertEquals(DeviceAdvisory.TightRamWarning, ui.first { it.spec.id == e2b }.advisory)
        assertEquals(DeviceAdvisory.InsufficientDiskSpace, ui.first { it.spec.id == e4b }.advisory)
        assertEquals(2, ui.size)

        val specsById = ui.associateBy { it.spec.id }
        assertEquals(ui.size, specsById.size)
    }

    @Test
    fun buildOfflineModelsUiKeepsFailedErrorAndRunningPercent() {
        val specs = GemmaModelCatalog.ALL
        val e2b = GemmaModelCatalog.ID_GEMMA4_E2B
        val e4b = GemmaModelCatalog.ID_GEMMA4_E4B
        val failed = DownloadProgressSnapshot(
            running = false,
            percent = 0,
            errorFa = "دانلود مدل ناموفق بود؛ دوباره تلاش کنید.",
        )
        val running = DownloadProgressSnapshot(
            running = true,
            percent = 37,
            bytesDownloaded = 370L,
            totalBytes = 1_000L,
        )

        val ui = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = emptyList(),
            advisories = emptyMap(),
            downloads = mapOf(e2b to failed, e4b to running),
        )

        val e2bDownload = ui.first { it.spec.id == e2b }.download
        assertFalse(e2bDownload!!.running)
        assertEquals(failed.errorFa, e2bDownload.errorFa)

        val e4bDownload = ui.first { it.spec.id == e4b }.download!!
        assertTrue(e4bDownload.running)
        assertEquals(37, e4bDownload.percent)
        assertNull(e4bDownload.errorFa)
    }

    @Test
    fun scanEnginePreferenceOfMapsEveryEnumNameAndFallsBackToAuto() {
        ScanEnginePreference.entries.forEach { preference ->
            assertEquals(preference, scanEnginePreferenceOf(preference.name))
        }
        assertEquals(ScanEnginePreference.Auto, scanEnginePreferenceOf(""))
        assertEquals(ScanEnginePreference.Auto, scanEnginePreferenceOf("   "))
        assertEquals(ScanEnginePreference.Auto, scanEnginePreferenceOf("no-such-engine"))
    }

    @Test
    fun modelSizeGiBFormatsWithPersianDigitsAndDecimalSeparator() {
        assertEquals("۲٫۴۸ GB", modelSizeGiBFa(2_481_831_936L))
        assertEquals("۳٫۴۹ GB", modelSizeGiBFa(3_486_040_064L))

        val formatted = modelSizeGiBFa(2_481_831_936L)
        assertFalse(formatted.any { it in '0'..'9' })
        assertFalse(formatted.contains(','))
        assertFalse(formatted.contains('.'))
        assertTrue(formatted.endsWith(" GB"))
    }

    @Test
    fun themePreferencesManagerSubscribesToSharedPreferenceChanges() {
        val code = codeOf("util/ThemePreferencesManager.kt")
        assertTrue(
            "ThemePreferencesManager no longer registers the shared-prefs change listener",
            code.contains("registerOnSharedPreferenceChangeListener(preferenceChangeListener)"),
        )
        assertTrue(
            "the shared-prefs listener no longer republishes read() into the StateFlow",
            code.contains("_preferences.value = read()"),
        )
    }

    @Test
    fun resolveDownloadSnapshot_reportsPausedProgressFromDiskWhenNoActiveWork() {
        val snapshot = resolveDownloadSnapshot(
            workSnapshot = null,
            partialBytesOnDisk = 1_000_000_000L,
            totalSizeBytes = 2_000_000_000L,
        )

        assertTrue(snapshot != null)
        assertEquals(DownloadStatus.Paused, snapshot!!.status)
        assertFalse(snapshot.running)
        assertEquals(50, snapshot.percent)
        assertEquals(1_000_000_000L, snapshot.bytesDownloaded)
        assertEquals(2_000_000_000L, snapshot.totalBytes)
        assertNull(snapshot.errorFa)
    }

    @Test
    fun resolveDownloadSnapshot_keepsRunningAndUsesMaxOfWorkAndDiskBytes() {
        val running = DownloadProgressSnapshot(
            running = true,
            percent = 10,
            bytesDownloaded = 200L,
            totalBytes = 1_000L,
        )

        val snapshot = resolveDownloadSnapshot(
            workSnapshot = running,
            partialBytesOnDisk = 500L,
            totalSizeBytes = 1_000L,
        )!!

        assertEquals(DownloadStatus.Running, snapshot.status)
        assertTrue(snapshot.running)
        assertEquals(500L, snapshot.bytesDownloaded)
        assertEquals(50, snapshot.percent)
    }

    @Test
    fun resolveDownloadSnapshot_keepsFailedErrorAndSavedBytes() {
        val failed = DownloadProgressSnapshot(
            running = false,
            percent = 0,
            errorFa = "خطا",
        )

        val snapshot = resolveDownloadSnapshot(
            workSnapshot = failed,
            partialBytesOnDisk = 250L,
            totalSizeBytes = 1_000L,
        )!!

        assertEquals(DownloadStatus.Failed, snapshot.status)
        assertEquals("خطا", snapshot.errorFa)
        assertEquals(250L, snapshot.bytesDownloaded)
        assertEquals(25, snapshot.percent)
    }

    @Test
    fun resolveDownloadSnapshot_failedUsesDiskPartialNotStaleWorkProgress() {
        val failed = DownloadProgressSnapshot(
            running = false,
            percent = 100,
            bytesDownloaded = 1_000L,
            totalBytes = 1_000L,
            errorFa = "خطا",
        )

        val snapshot = resolveDownloadSnapshot(
            workSnapshot = failed,
            partialBytesOnDisk = 0L,
            totalSizeBytes = 1_000L,
        )!!

        assertEquals(DownloadStatus.Failed, snapshot.status)
        assertFalse(snapshot.running)
        assertEquals(0L, snapshot.bytesDownloaded)
        assertEquals(0, snapshot.percent)
        assertEquals("خطا", snapshot.errorFa)
    }

    @Test
    fun resolveDownloadSnapshot_failedComputesPercentFromDiskPartial() {
        val failed = DownloadProgressSnapshot(
            running = false,
            percent = 0,
            bytesDownloaded = 0L,
            totalBytes = 1_000L,
            errorFa = "خطا",
        )

        val snapshot = resolveDownloadSnapshot(
            workSnapshot = failed,
            partialBytesOnDisk = 250L,
            totalSizeBytes = 1_000L,
        )!!

        assertEquals(DownloadStatus.Failed, snapshot.status)
        assertEquals(250L, snapshot.bytesDownloaded)
        assertEquals(25, snapshot.percent)
        assertEquals("خطا", snapshot.errorFa)
    }

    @Test
    fun resolveDownloadSnapshot_returnsNullWhenIdleAndNoPartialBytes() {
        assertNull(
            resolveDownloadSnapshot(
                workSnapshot = null,
                partialBytesOnDisk = 0L,
                totalSizeBytes = 1_000L,
            ),
        )
    }

    @Test
    fun buildOfflineModelsUi_marksOnlyRecommendedNotInstalledModel() {
        val specs = GemmaModelCatalog.ALL
        val e2b = GemmaModelCatalog.ID_GEMMA4_E2B
        val e4b = GemmaModelCatalog.ID_GEMMA4_E4B

        val ui = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = listOf(e2b),
            advisories = emptyMap(),
            downloads = emptyMap(),
            recommendedModelId = e4b,
        )

        val expectedIds = specs.filter { it.isDirectlyDownloadable }.map { it.id }
        assertEquals(expectedIds, ui.map { it.spec.id })
        assertTrue(ui.first { it.spec.id == e4b }.isRecommended)
        assertTrue(ui.filter { it.spec.id != e4b }.none { it.isRecommended })

        val uiWithRecommendedInstalled = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = listOf(e2b),
            advisories = emptyMap(),
            downloads = emptyMap(),
            recommendedModelId = e2b,
        )
        assertTrue(uiWithRecommendedInstalled.none { it.isRecommended })

        val uiWithoutRecommendation = buildOfflineModelsUi(
            specs = specs,
            activeModelId = "",
            installedIds = emptyList(),
            advisories = emptyMap(),
            downloads = emptyMap(),
        )
        assertTrue(uiWithoutRecommendation.none { it.isRecommended })
    }

    @Test
    fun modelSizeGbEn_formatsWithAsciiDigitsAndGbUnit() {
        assertEquals("2.48 GB", modelSizeGbEn(2_481_831_936L))
        assertEquals("8.05 GB", modelSizeGbEn(8_052_961_280L))
        assertEquals("0.00 GB", modelSizeGbEn(-10L))
    }

    @Test
    fun downloadSpeedEn_formatsKbAndMbAndHidesZeroOrNegative() {
        assertNull(downloadSpeedEn(0L))
        assertNull(downloadSpeedEn(-5L))
        assertEquals("512 KB/s", downloadSpeedEn(512_000L))
        assertEquals("1 KB/s", downloadSpeedEn(1L))
        assertEquals("4.3 MB/s", downloadSpeedEn(4_250_000L))
    }

    @Test
    fun resolveDownloadSnapshot_preservesSpeedOnlyWhileRunning() {
        val running = DownloadProgressSnapshot(
            running = true,
            percent = 10,
            bytesDownloaded = 200L,
            totalBytes = 1_000L,
            speedBytesPerSecond = 2_500_000L,
        )
        val paused = DownloadProgressSnapshot(
            running = false,
            percent = 10,
            bytesDownloaded = 200L,
            totalBytes = 1_000L,
            speedBytesPerSecond = 2_500_000L,
        )
        val failed = DownloadProgressSnapshot(
            running = false,
            percent = 10,
            bytesDownloaded = 200L,
            totalBytes = 1_000L,
            errorFa = "خطا",
            speedBytesPerSecond = 2_500_000L,
        )

        val runningOut = resolveDownloadSnapshot(running, 200L, 1_000L)!!
        assertEquals(2_500_000L, runningOut.speedBytesPerSecond)
        assertEquals(DownloadStatus.Running, runningOut.status)

        val pausedOut = resolveDownloadSnapshot(paused, 200L, 1_000L)!!
        assertEquals(DownloadStatus.Paused, pausedOut.status)
        assertEquals(0L, pausedOut.speedBytesPerSecond)

        val failedOut = resolveDownloadSnapshot(failed, 200L, 1_000L)!!
        assertEquals(DownloadStatus.Failed, failedOut.status)
        assertEquals(0L, failedOut.speedBytesPerSecond)
    }

    // ================================================================
    // Helpers
    // ================================================================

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
}
