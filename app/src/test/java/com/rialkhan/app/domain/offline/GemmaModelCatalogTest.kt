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
        val exactRam = spec.recommendedRamGb * 1_000_000_000L
        val exactDisk = spec.sizeBytes + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES

        assertEquals(
            DeviceAdvisory.Recommended,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = exactRam, freeStorageBytes = exactDisk),
        )
        assertEquals(
            DeviceAdvisory.TightRamWarning,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = exactRam - 1L, freeStorageBytes = exactDisk),
        )
        assertEquals(
            DeviceAdvisory.InsufficientDiskSpace,
            DeviceCapabilityRules.assessModelFit(spec, totalRamBytes = exactRam, freeStorageBytes = exactDisk - 1L),
        )
    }

    @Test
    fun everyAdvisoryCarriesANonBlankPersianLabel() {
        DeviceAdvisory.entries.forEach { advisory ->
            assertTrue(advisory.labelFa.isNotBlank())
        }
    }
}
