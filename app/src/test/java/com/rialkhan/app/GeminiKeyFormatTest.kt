package com.rialkhan.app

import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.GeminiKeyFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASKS.md §6.1 — "آزمون اعتبارسنجی فرمت کلیدهای API جمنای (`AIza...`)".
 * Vectors use the documented shape (AIza + 35 characters) rather than any real credential.
 */
class GeminiKeyFormatTest {

    private val wellFormed = "AIza" + "a".repeat(35)

    @Test
    fun acceptsTheDocumentedThirtyNineCharacterKey() {
        assertEquals(39, wellFormed.length)
        assertEquals(ApiKeyValidation.Valid, GeminiKeyFormat.validate(wellFormed))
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
    fun rejectsInteriorWhitespaceThatSurvivesTrimming() {
        assertTrue(GeminiKeyFormat.validate("AIza" + "a".repeat(10) + " " + "a".repeat(25))
            is ApiKeyValidation.Invalid)
    }

    @Test
    fun masksWithoutLeakingTheWholeSecret() {
        val masked = GeminiKeyFormat.mask(wellFormed)
        assertTrue("masked form must stay short", masked.length <= 12)
        assertTrue("masked form keeps the recognisable prefix", masked.startsWith("AIza"))
        assertEquals("", GeminiKeyFormat.mask(null))
        assertEquals("••••", GeminiKeyFormat.mask("short"))
    }
}
