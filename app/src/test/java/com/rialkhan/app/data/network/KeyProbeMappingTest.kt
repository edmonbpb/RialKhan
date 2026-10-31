package com.rialkhan.app.data.network

import com.rialkhan.app.ui.viewmodel.normalizePastedKey
import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.GeminiKeyFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W2 — the two pure rules behind the key wizard's probe, held without a socket and without Robolectric:
 * the status table that decides which sentence the user sees, and the paste cleaner that turns a key
 * copied off a wrapped line back into one run of characters.
 */
class KeyProbeMappingTest {

    /** The documented API-layer refusal: JSON, so the key — not the route — is what was refused. */
    private val apiJsonErrorBody = """{"error":{"code":403,"message":"API key not valid."}}"""

    /** The edge refusal page measured on the phone: HTML, so the Gemini API layer never wrote it. */
    private val edgeHtmlBody = "<!DOCTYPE html><html><body><p>403. That's an error.</p></body></html>"

    @Test
    fun a200IsTheOnlyGreen() {
        assertEquals(KeyProbeResult.Ok, classifyKeyProbe(200, null))
    }

    @Test
    fun badRequestAndUnauthenticatedAreTheKey() {
        assertEquals(KeyProbeResult.InvalidKey, classifyKeyProbe(400, apiJsonErrorBody))
        assertEquals(KeyProbeResult.InvalidKey, classifyKeyProbe(401, null))
    }

    /** A 403 the API layer wrote is its own refusal of the key. */
    @Test
    fun aForbiddenCarryingApiJsonIsTheKey() {
        assertEquals(KeyProbeResult.InvalidKey, classifyKeyProbe(403, apiJsonErrorBody))
    }

    /** The same 403 with an HTML page is the route refusing, and must never be read as a bad key. */
    @Test
    fun aForbiddenCarryingAnHtmlPageIsTheRoute() {
        assertEquals(KeyProbeResult.PathRefused, classifyKeyProbe(403, edgeHtmlBody))
    }

    @Test
    fun tooManyRequestsAreASpentQuota() {
        assertEquals(KeyProbeResult.Quota, classifyKeyProbe(429, apiJsonErrorBody))
    }

    @Test
    fun anyOtherStatusAndNoStatusAtAllAreUnreachable() {
        assertEquals(KeyProbeResult.Unreachable, classifyKeyProbe(500, null))
        assertEquals(KeyProbeResult.Unreachable, classifyKeyProbe(0, ""))
    }

    /** A key pasted off a wrapped line arrives whole: every space, tab and newline goes. */
    @Test
    fun aWrappedKeyLosesItsNewlineAndSpaces() {
        val key = "AIza" + "A".repeat(35)
        val pasted = key.substring(0, 12) + "\n  " + key.substring(12) + "\t"
        assertEquals(key, normalizePastedKey(pasted))
        assertTrue(GeminiKeyFormat.validate(normalizePastedKey(pasted)) is ApiKeyValidation.Valid)
    }

    /** Cleaning whitespace is not the same as accepting text: a sentence stays a sentence. */
    @Test
    fun anOrdinarySentenceIsStillNotAKey() {
        val sentence = "this is a sentence, not a key"
        assertTrue(GeminiKeyFormat.validate(normalizePastedKey(sentence)) is ApiKeyValidation.Invalid)
    }
}
