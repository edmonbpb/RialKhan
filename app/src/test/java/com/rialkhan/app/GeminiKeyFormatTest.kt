package com.rialkhan.app

import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.GeminiKeyFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASKS.md §6.1 — "آزمون اعتبارسنجی فرمت کلیدهای API جمنای".
 * Google rotated the key format, so both shapes are covered: `AIza` + 35 characters, and the
 * newer AI Studio `AQ` + dotted body. Every vector here is synthetic and shape-only — the test
 * never touches `.env` and never carries a real credential.
 */
class GeminiKeyFormatTest {

    private val wellFormed = "AIza" + "a".repeat(35)

    private val modernWellFormed = "AQ." + "a".repeat(40)

    @Test
    fun acceptsTheDocumentedThirtyNineCharacterKey() {
        assertEquals(39, wellFormed.length)
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate(wellFormed))
    }

    @Test
    fun acceptsTheModernDottedAiStudioKeyShape() {
        assertEquals(43, modernWellFormed.length)
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate(modernWellFormed))
        // کلیدهای جدید می‌توانند چند نقطه داشته باشند، نه فقط یکی پس از پیشوند «AQ».
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate("AQ.aaaa.bbbb" + "c".repeat(33)))
        // Both ends of the accepted length window.
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate("AQ." + "a".repeat(37)))
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate("AQ." + "a".repeat(50)))
    }

    @Test
    fun treatsBlankAndMissingAsEmptyNotInvalid() {
        assertEquals(ApiKeyValidation.Empty, GeminiKeyFormat.validate(""))
        assertEquals(ApiKeyValidation.Empty, GeminiKeyFormat.validate("   "))
        assertEquals(ApiKeyValidation.Empty, GeminiKeyFormat.validate(null))
    }

    @Test
    fun rejectsKeysWithoutTheAiPrefix() {
        val result = GeminiKeyFormat.validate("abcd" + "a".repeat(35))
        assertTrue(
            "a key that does not start with the prefix must be refused",
            result is ApiKeyValidation.Invalid,
        )
    }

    @Test
    fun rejectsWrongLengthKeys() {
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(20)) is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(34)) is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(36)) is ApiKeyValidation.Invalid)
    }

    @Test
    fun rejectsThePackagedPlaceholderText() {
        // `.env.example` ships this value; treating it as a key would send junk to Google.
        val result = GeminiKeyFormat.validate("MY_GEMINI_API_KEY")
        assertTrue("the sample placeholder must not read as a key", result is ApiKeyValidation.Invalid)
        assertFalse("a placeholder is not the same as an empty field", result == ApiKeyValidation.Empty)
    }

    @Test
    fun rejectsTruncatedAndOversizedModernKeys() {
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(20)) is ApiKeyValidation.Invalid)
        // 39 characters is the classic length, not a valid new-style key.
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(36)) is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(51)) is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(400)) is ApiKeyValidation.Invalid)
    }

    @Test
    fun rejectsDotlessKeysThatOnlyMimicTheNewPrefix() {
        assertTrue(GeminiKeyFormat.validate("AQ" + "a".repeat(41)) is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(40) + "!!") is ApiKeyValidation.Invalid)
    }

    @Test
    fun rejectsInteriorWhitespaceThatSurvivesTrimming() {
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(10) + " " + "a".repeat(25))
            is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(10) + "\n" + "a".repeat(25))
            is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(10) + "\n" + "a".repeat(30))
            is ApiKeyValidation.Invalid)
        assertTrue(GeminiKeyFormat.validate("AQ." + "a".repeat(10) + " " + "a".repeat(29))
            is ApiKeyValidation.Invalid)
        // Padding around a pasted key is harmless and still trims away.
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate("  \n$wellFormed\n "))
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate("\t$modernWellFormed\n"))
    }

    @Test
    fun invalidReasonsNameBothAcceptedFormats() {
        val placeholder = GeminiKeyFormat.validate("MY_GEMINI_API_KEY")
        val dotless = GeminiKeyFormat.validate("AQ" + "a".repeat(41))
        listOf(placeholder, dotless).forEach { result ->
            val reason = (result as ApiKeyValidation.Invalid).reasonFa
            assertTrue("the message must name the classic shape: $reason", reason.contains("AIza"))
            assertTrue("the message must name the new shape: $reason", reason.contains("AQ"))
            assertFalse(
                "no foreign-script characters in the Persian copy",
                reason.any { it.code in 0x0900..0x09FF || it.code in 0x4E00..0x9FFF },
            )
        }
    }

    @Test
    fun masksWithoutLeakingTheWholeSecret() {
        val masked = GeminiKeyFormat.mask(wellFormed)
        assertTrue("masked form must stay short", masked.length <= 12)
        assertTrue("masked form keeps the recognisable prefix", masked.startsWith("AIza"))
        assertEquals("", GeminiKeyFormat.mask(null))
        assertEquals("••••", GeminiKeyFormat.mask("short"))
    }

    @Test
    fun masksBothKeyShapesToTheOuterFourCharacters() {
        listOf(wellFormed, modernWellFormed, "AQ.aaaa.bbbb" + "c".repeat(33)).forEach { key ->
            val masked = GeminiKeyFormat.mask(key)
            assertEquals(
                "only the first and last four may survive",
                key.take(4) + "…" + key.takeLast(4),
                masked,
            )
            assertEquals(9, masked.length)
            assertFalse("masking must stay one-way", masked.contains(key))
            assertFalse(masked.contains(key.drop(4).dropLast(4)))
        }
    }
}
