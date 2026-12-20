package com.rialkhan.app.domain.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM-pure tests for the open Gemma catalog and the soft device-advisory rules. No Android
 * classes are touched: the decision logic lives in [DeviceCapabilityRules].
 */
class GemmaModelCatalogTest {

    @Test
    fun catalogHasFourUniqueIdsAndAllSupportVision() {
        val all = GemmaModelCatalog.ALL
        assertEquals(4, all.size)
        assertEquals(4, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.supportsVision })
        assertTrue(all.all { it.displayNameFa.isNotBlank() })
        assertTrue(all.all { it.familyLabel.isNotBlank() })
        assertTrue(all.all { it.fileName.isNotBlank() })
    }

    @Test
    fun gemma4EntriesMatchVerifiedSizesChecksumsAndUrlsAndAreDirectlyDownloadable() {
        val e2b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        assertEquals("Gemma 4 E2B", e2b.displayNameFa)
        assertEquals("gemma-4-E2B-it.litertlm", e2b.fileName)
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            e2b.downloadUrl,
        )
        assertEquals(2_481_831_936L, e2b.sizeBytes)
        assertEquals("3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", e2b.sha256)
        assertEquals(4, e2b.recommendedRamGb)
        assertFalse(e2b.requiresHuggingFaceAccess)
        assertTrue(e2b.isDirectlyDownloadable)

        val e4b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E4B)
        assertEquals("Gemma 4 E4B", e4b.displayNameFa)
        assertEquals("gemma-4-E4B-it.litertlm", e4b.fileName)
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
            e4b.downloadUrl,
        )
        assertEquals(3_486_040_064L, e4b.sizeBytes)
        assertEquals("5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", e4b.sha256)
        assertEquals(6, e4b.recommendedRamGb)
        assertFalse(e4b.requiresHuggingFaceAccess)
        assertTrue(e4b.isDirectlyDownloadable)
    }

    @Test
    fun gatedGemma3nEntriesStayVisibleWithNoChecksumAndAreNotDirectlyDownloadable() {
        val e2b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA3N_E2B)
        assertEquals("gemma-3n-E2B-it-int4.litertlm", e2b.fileName)
        assertEquals(
            "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
            e2b.downloadUrl,
        )
        assertEquals(3_655_827_456L, e2b.sizeBytes)
        assertEquals(4, e2b.recommendedRamGb)
        assertTrue(e2b.requiresHuggingFaceAccess)
        assertTrue(e2b.sha256.isBlank())
        assertFalse(e2b.isDirectlyDownloadable)

        val e4b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA3N_E4B)
        assertEquals("gemma-3n-E4B-it-int4.litertlm", e4b.fileName)
        assertEquals(
            "https://huggingface.co/google/gemma-3n-E4B-it-litert-lm/resolve/main/gemma-3n-E4B-it-int4.litertlm",
            e4b.downloadUrl,
        )
        assertEquals(4_919_541_760L, e4b.sizeBytes)
        assertEquals(6, e4b.recommendedRamGb)
        assertTrue(e4b.requiresHuggingFaceAccess)
        assertTrue(e4b.sha256.isBlank())
        assertFalse(e4b.isDirectlyDownloadable)

        // Both gated models remain in the visible catalog, never hidden.
        val ids = GemmaModelCatalog.ALL.map { it.id }
        assertTrue(GemmaModelCatalog.ID_GEMMA3N_E2B in ids)
        assertTrue(GemmaModelCatalog.ID_GEMMA3N_E4B in ids)
    }

    @Test
    fun byIdAndRequireByIdResolveKnownIdsAndRejectUnknownOnes() {
        val known = GemmaModelCatalog.byId(GemmaModelCatalog.ID_GEMMA4_E4B)
        assertNotNull(known)
        assertEquals(GemmaModelCatalog.ID_GEMMA4_E4B, known?.id)

        assertTrue(GemmaModelCatalog.byId("no-such-model") == null)

        val failure = runCatching { GemmaModelCatalog.requireById("no-such-model") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun plentyOfRamAndDiskIsRecommended() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val advisory = DeviceCapabilityRules.assessModelFit(
            spec = spec,
            totalRamBytes = 12_000_000_000L,
            freeStorageBytes = spec.sizeBytes + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES + 1_000_000_000L,
        )
        assertEquals(DeviceAdvisory.Recommended, advisory)
    }

    @Test
    fun lowRamWithEnoughDiskWarnsButNeverBlocks() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val advisory = DeviceCapabilityRules.assessModelFit(
            spec = spec,
            totalRamBytes = 2_000_000_000L,
            freeStorageBytes = spec.sizeBytes + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES + 10_000_000L,
        )
        assertEquals(DeviceAdvisory.TightRamWarning, advisory)
    }

    @Test
    fun insufficientDiskTakesPriorityEvenWhenRamIsLow() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA3N_E4B)
        val advisory = DeviceCapabilityRules.assessModelFit(
            spec = spec,
            totalRamBytes = 1_000_000_000L,
            freeStorageBytes = 0L,
        )
        assertEquals(DeviceAdvisory.InsufficientDiskSpace, advisory)
    }

    @Test
    fun exactBoundariesAreEnoughForBothDiskAndRam() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val minRam = spec.recommendedRamGb * 1_000_000_000L *
            DeviceCapabilityRules.RAM_USABLE_RATIO_PERCENT / 100
        assertEquals(3_600_000_000L, minRam)
        val exactDisk = spec.sizeBytes + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES

        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = minRam, freeStorageBytes = exactDisk),
        )
        assertEquals(
            DeviceAdvisory.TightRamWarning,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = minRam - 1L, freeStorageBytes = exactDisk),
        )
        assertEquals(
            DeviceAdvisory.InsufficientDiskSpace,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = minRam, freeStorageBytes = exactDisk - 1L),
        )
    }

    @Test
    fun marketedRamSizesAreClassifiedWithTenPercentKernelTolerance() {
        val e2b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val e4b = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E4B)
        val plentyOfDisk = 105_519_587_328L

        // Marketed 4 GB phone reports ~3.85 GB after kernel/GPU/modem carve-outs.
        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFit(e2b, totalRamBytes = 3_850_000_000L, freeStorageBytes = plentyOfDisk),
        )
        // Marketed 6 GB phone reports ~5.65 GB; E4B becomes recommended.
        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFit(e4b, totalRamBytes = 5_650_000_000L, freeStorageBytes = plentyOfDisk),
        )
        // A 3 GB phone (~2.9 GB reported) is still flagged for E2B.
        assertEquals(
            DeviceAdvisory.TightRamWarning,
            DeviceCapabilityRules.assessModelFit(e2b, totalRamBytes = 2_900_000_000L, freeStorageBytes = plentyOfDisk),
        )
    }

    @Test
    fun parseCpuCoreCount_handlesRangesListsSinglesAndInvalidInput() {
        assertEquals(8, parseCpuCoreCount("0-7"))
        assertEquals(6, parseCpuCoreCount("0-3,6-7"))
        assertEquals(1, parseCpuCoreCount("0"))
        assertEquals(null, parseCpuCoreCount(""))
        assertEquals(null, parseCpuCoreCount(null))
        assertEquals(null, parseCpuCoreCount("bad"))
    }

    @Test
    fun everyAdvisoryCarriesANonBlankPersianLabel() {
        DeviceAdvisory.entries.forEach { advisory ->
            assertTrue(advisory.labelFa.isNotBlank())
        }
    }

    private fun profile(
        totalRamBytes: Long,
        availableRamBytes: Long = totalRamBytes,
        isLowMemory: Boolean = false,
        freeStorageBytes: Long,
        totalStorageBytes: Long = freeStorageBytes,
        cpuCores: Int = 8,
        supportedAbis: List<String> = listOf("arm64-v8a"),
        androidSdkInt: Int = 34,
    ) = DeviceHardwareProfile(
        totalRamBytes = totalRamBytes,
        availableRamBytes = availableRamBytes,
        isLowMemory = isLowMemory,
        freeStorageBytes = freeStorageBytes,
        totalStorageBytes = totalStorageBytes,
        cpuCores = cpuCores,
        supportedAbis = supportedAbis,
        androidSdkInt = androidSdkInt,
    )

    @Test
    fun resumeStorageCheckSubtractsAlreadyDownloadedBytes() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val partialBytes = 2_000_000_000L
        val freeStorageBytes = 1_200_000_000L

        assertTrue(
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, partialBytes, freeStorageBytes),
        )
        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = partialBytes,
            ),
        )
        assertFalse(
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, partialBytes = 0L, freeStorageBytes = freeStorageBytes),
        )
        assertEquals(
            DeviceAdvisory.InsufficientDiskSpace,
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = 0L,
            ),
        )
    }

    @Test
    fun resumeStorageCheckTreatsCorruptOversizedPartialAsZero() {
        val spec = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA4_E2B)
        val oversizedPartial = spec.sizeBytes + 10L
        val freeStorageBytes = DeviceCapabilityRules.STORAGE_HEADROOM_BYTES + 10L

        assertFalse(
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, oversizedPartial, freeStorageBytes),
        )
        assertEquals(
            DeviceAdvisory.InsufficientDiskSpace,
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = oversizedPartial,
            ),
        )
        // Oversized corrupt .part must behave exactly like no partial at all.
        assertEquals(
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, partialBytes = 0L, freeStorageBytes = freeStorageBytes),
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, oversizedPartial, freeStorageBytes),
        )
        assertEquals(
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = 0L,
            ),
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = oversizedPartial,
            ),
        )

        // A valid near-complete partial still passes with the same free storage.
        val validPartial = spec.sizeBytes - 5L
        assertTrue(
            DeviceCapabilityRules.hasEnoughStorageToResume(spec, validPartial, freeStorageBytes),
        )
        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = 8_000_000_000L,
                freeStorageBytes = freeStorageBytes,
                partialBytes = validPartial,
            ),
        )
    }

    @Test
    fun recommendBestModel_highEndPhonePrefersGemma4E4B() {
        val rec = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 8_000_000_000L,
                availableRamBytes = 5_000_000_000L,
                freeStorageBytes = 20_000_000_000L,
            ),
        )
        assertEquals(GemmaModelCatalog.ID_GEMMA4_E4B, rec.recommendedModelId)
        assertTrue(rec.warningsFa.isEmpty())
        assertTrue(rec.summaryReasonFa.isNotBlank())
        assertTrue(rec.summaryReasonFa.contains("Gemma 4 E4B"))
    }

    @Test
    fun recommendBestModel_midRangePhonePrefersGemma4E2B() {
        val rec = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 4_000_000_000L,
                availableRamBytes = 2_000_000_000L,
                freeStorageBytes = 10_000_000_000L,
            ),
        )
        assertEquals(GemmaModelCatalog.ID_GEMMA4_E2B, rec.recommendedModelId)
        assertFalse(rec.recommendedModelId == GemmaModelCatalog.ID_GEMMA3N_E2B)
        assertFalse(rec.recommendedModelId == GemmaModelCatalog.ID_GEMMA3N_E4B)
    }

    @Test
    fun recommendBestModel_lowRamOrInsufficientDiskReturnsNullHonestly() {
        val lowRam = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 2_000_000_000L,
                availableRamBytes = 2_000_000_000L,
                freeStorageBytes = 10_000_000_000L,
            ),
        )
        assertTrue(lowRam.recommendedModelId == null)
        assertTrue(lowRam.warningsFa.any { it.contains("رم") })

        val lowDisk = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 8_000_000_000L,
                availableRamBytes = 5_000_000_000L,
                freeStorageBytes = 1_000_000_000L,
            ),
        )
        assertTrue(lowDisk.recommendedModelId == null)
        assertTrue(lowDisk.warningsFa.any { it.contains("فضا") })

        val gatedOnly = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL.filter { !it.isDirectlyDownloadable },
            profile = profile(
                totalRamBytes = 8_000_000_000L,
                availableRamBytes = 5_000_000_000L,
                freeStorageBytes = 20_000_000_000L,
            ),
        )
        assertTrue(gatedOnly.recommendedModelId == null)
    }

    @Test
    fun recommendBestModel_nonArm64AbiWarnsAndDoesNotRecommend() {
        val rec = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 8_000_000_000L,
                availableRamBytes = 5_000_000_000L,
                freeStorageBytes = 20_000_000_000L,
                supportedAbis = listOf("armeabi-v7a"),
            ),
        )
        assertTrue(rec.recommendedModelId == null)
        assertTrue(rec.warningsFa.any { it.contains("arm64-v8a") })
    }

    @Test
    fun recommendBestModel_formatsGbValuesInEnglishLtrInSummaryAndWarnings() {
        val rec = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 8_052_961_280L,
                availableRamBytes = 3_000_000_000L,
                freeStorageBytes = 105_519_587_328L,
                cpuCores = 8,
                androidSdkInt = 36,
            ),
        )
        assertEquals(GemmaModelCatalog.ID_GEMMA4_E4B, rec.recommendedModelId)
        assertTrue(rec.summaryReasonFa.contains("\u20668.05 GB\u2069"))
        assertTrue(rec.summaryReasonFa.contains("\u2066105.52 GB\u2069"))

        val lowDisk = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile(
                totalRamBytes = 8_052_961_280L,
                availableRamBytes = 3_000_000_000L,
                freeStorageBytes = 1_000_000_000L,
                cpuCores = 8,
                androidSdkInt = 36,
            ),
        )
        assertTrue(
            lowDisk.warningsFa.any { it.contains("\u2066") && it.contains("GB\u2069") },
        )
    }

    @Test
    fun recommendBestModel_lowAvailableRamAddsSoftWarningWithoutHidingModels() {
        val specs = GemmaModelCatalog.ALL
        val rec = DeviceCapabilityRules.recommendBestModel(
            specs = specs,
            profile = profile(
                totalRamBytes = 8_000_000_000L,
                availableRamBytes = 800_000_000L,
                isLowMemory = true,
                freeStorageBytes = 20_000_000_000L,
            ),
        )
        assertTrue(rec.warningsFa.any { it.contains("رم") })
        assertEquals(specs.size, rec.perModelAdvisory.size)
        assertTrue(specs.all { it.id in rec.perModelAdvisory })
    }
}
