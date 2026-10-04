package com.rialkhan.app.data.network

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASKS.md §3.2 and SPEC.md §2.3 — model ids rotate and a key is not allowed to use every one of
 * them, so the client has to discover what a key really sees instead of inventing an id. These
 * cover the parsing and the "is this id the problem?" gate; no network, no Robolectric.
 */
class GeminiModelDiscoveryTest {

    private val discoveryBody = """
        {
          "models": [
            {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent", "streamGenerateContent"]},
            {"name": "models/gemini-2.5-pro", "supportedGenerationMethods": ["generateContent", "countTokens"]},
            {"name": "models/text-embedding-004", "supportedGenerationMethods": ["embedContent"]},
            {"name": "models/gemini-1.5-flash"}
          ]
        }
    """.trimIndent()

    private val discovered = parseGeminiModelList(discoveryBody)

    @Test
    fun readsEveryModelNameTheKeyCanBeShown() {
        assertEquals(
            listOf("gemini-2.5-flash", "gemini-2.5-pro", "text-embedding-004", "gemini-1.5-flash"),
            discovered.modelIds(requiredMethod = null),
        )
    }

    @Test
    fun keepsOnlyTheModelsAdvertisingGenerateContent() {
        assertEquals(
            listOf("gemini-2.5-flash", "gemini-2.5-pro"),
            discovered.modelIds(GEMINI_GENERATE_CONTENT_METHOD),
        )
    }

    /** A model whose capability list Google did not send stays out; guessing here caused the old silent swap. */
    @Test
    fun anUnknownCapabilityIsNeverCountedAsGenerateContent() {
        assertFalse(discovered.modelIds().contains("gemini-1.5-flash"))
        assertTrue(discovered.modelIds(requiredMethod = null).contains("gemini-1.5-flash"))
    }

    @Test
    fun resourceNamesAreStrippedToTheIdTheUrlWants() {
        assertEquals("gemini-2.5-flash", modelIdOf("models/gemini-2.5-flash"))
        assertEquals("gemini-2.0-flash", modelIdOf("publishers/google/models/gemini-2.0-flash"))
        assertNull(modelIdOf("models/"))
        assertNull(modelIdOf(null))
    }

    @Test
    fun garbageDiscoveryBodiesProduceNoIdsInsteadOfAFabricatedOne() {
        listOf("<html>502 Bad Gateway</html>", "", "null", """{"models":[]}""", """{"models":null}""")
            .forEach { body ->
                assertTrue("[$body] should parse to nothing", parseGeminiModelList(body).isEmpty())
            }
    }

    @Test
    fun anErrorObjectIsNotMistakenForAModelList() {
        val body = """{"error":{"code":403,"message":"API key not valid.","status":"PERMISSION_DENIED"}}"""
        assertTrue(parseGeminiModelList(body).isEmpty())
    }

    // ---- which failures are really about the model id ---------------------------------------

    @Test
    fun aFourOhFourMakesTheModelIdTheSuspect() {
        assertTrue(isModelUnavailableResponse(404, "", GeminiClient.DEFAULT_MODEL))
    }

    @Test
    fun aPermissionErrorNamingTheModelIdIsAModelProblem() {
        val refused = """{"error":{"code":403,"message":"403 Publisher Model `projects/p/locations/l/publishers/google/models/${GeminiClient.DEFAULT_MODEL}` was not found or your project does not have access to it.","status":"PERMISSION_DENIED"}}"""
        assertTrue(isModelUnavailableResponse(403, refused, GeminiClient.DEFAULT_MODEL))

        val notFound = """{"error":{"code":400,"message":"Model [models/gemini-9.0-ultra] was not found.","status":"NOT_FOUND"}}"""
        assertTrue(isModelUnavailableResponse(400, notFound, "gemini-9.0-ultra"))
    }

    /** A geo block must never be laundered into "let's try another model" — that is the lie by omission. */
    @Test
    fun aGeographicBlockIsNeverAModelProblem() {
        val geo = """{"error":{"code":403,"message":"User location is not supported for the API use of ${GeminiClient.DEFAULT_MODEL}.","status":"PERMISSION_DENIED"}}"""
        assertFalse(isModelUnavailableResponse(403, geo, GeminiClient.DEFAULT_MODEL))
    }

    @Test
    fun aBadKeyOrAServiceFailureIsNotAModelProblem() {
        val key = """{"error":{"code":403,"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED"}}"""
        assertFalse(isModelUnavailableResponse(403, key, GeminiClient.DEFAULT_MODEL))
        assertFalse(isModelUnavailableResponse(503, "error", GeminiClient.DEFAULT_MODEL))
        assertFalse(isModelUnavailableResponse(200, "", GeminiClient.DEFAULT_MODEL))
    }

    // ---- the key stays out of the URL -------------------------------------------------------

    @Test
    fun theGenerateContentUrlCarriesNoKey() {
        val url = geminiGenerateContentUrl(GeminiClient.DEFAULT_MODEL)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent", url)
        assertFalse(url.contains("?"))
        assertFalse(url.contains("key="))
    }

    @Test
    fun theKeyTravelsInADedicatedHeader() {
        assertEquals("x-goog-api-key", GEMINI_API_KEY_HEADER)
    }

    @Test
    fun theDefaultIdStaysTheOneSpecPinsAndNoSecondIdIsHardcoded() {
        assertEquals("gemini-2.5-flash", GeminiClient.DEFAULT_MODEL)
        assertTrue(
            "an invented fallback id is how a refused key becomes 'no text returned'",
            staticStringConstants(GeminiClient::class.java).none { it == "gemini-1.5-flash" },
        )
    }

    // ---- the system instruction is its own structure, with no fabricated role -----------------

    @Test
    fun systemInstructionHasNoRoleFieldAtAll() {
        assertTrue(
            staticFieldNames(GeminiSystemInstruction::class.java).none { it.contains("role", ignoreCase = true) },
        )
        assertFalse("Content still needs its role", staticFieldNames(GeminiContent::class.java).none { it.contains("role") })
    }

    @Test
    fun systemInstructionSerialisesUnderTheProtoNameWithoutASystemRole() {
        val json = Gson().toJson(
            GeminiRequestBody(
                contents = listOf(GeminiContent(role = "user", parts = listOf(GeminiPart.TextPart("چقدر است؟")))),
                systemInstruction = GeminiSystemInstruction(parts = listOf(GeminiPart.TextPart("دستیار مالی"))),
            ),
        )
        assertTrue(json.contains("\"system_instruction\""))
        assertTrue(json.contains("\"parts\""))
        assertFalse("a role of \"system\" makes Google reject the whole request", json.contains("\"system\""))
        assertFalse(json.contains("null"))
    }

    private fun staticFieldNames(of: Class<*>): List<String> = of.declaredFields.map { it.name }

    private fun staticStringConstants(of: Class<*>): List<String> = of.declaredFields
        .filter { it.type == String::class.java }
        .map { field ->
            field.isAccessible = true
            runCatching { field.get(null) as? String }.getOrNull()
        }
        .filterNotNull()
}
