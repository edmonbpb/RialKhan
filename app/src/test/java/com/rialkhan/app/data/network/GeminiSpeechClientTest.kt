package com.rialkhan.app.data.network

import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.Base64
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cloud voice's request, its answer, and the six ways it can fail — all of it on a bare JVM.
 *
 * Three measured facts from `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md` sit behind
 * this class, and none of them came from the API documentation:
 *  - the working body names the voice `voiceConfig.voice`; the documented older name
 *    `voiceConfig.preNamedVoice` is refused outright with HTTP 400 `Unknown name "preNamedVoice" at
 *    'generation_config.speech_config.voice_config'`, so [theRequestBodyIsTheMeasuredShapeAndNeverTheRejectedOldName]
 *    pins the accepted spelling and forbids the rejected one;
 *  - a successful answer carries `candidates[0].content.parts[0].inlineData` with `mimeType`
 *    `audio/wav` and base64 `data` that decoded to 777,956 bytes of RIFF/WAVE, so
 *    [aTwoOhundredCarryingInlineDataYieldsTheDecodedBytes] hands that shape through the same parser
 *    production uses, with the real JDK decoder on the default seam;
 *  - a 200 whose parts carry only `text` is not a success and not a refusal either: the reading simply
 *    never happened, which is what [SpeechResult.NoAudio] exists to say.
 *
 * No socket and no server. [SpeechTransport] is the seam: the fake counts its own calls, so
 * "blank text performs no request" is a counter reading rather than a claim, and every canned answer is
 * a [SpeechRawAnswer] built in this file. `AppNetworkManager` is constructed only because
 * [GeminiSpeechClient] takes it for its default transport — the fake replaces that transport, so no
 * resolver, proxy or connection is ever built from it.
 *
 * No Persian is typed into this file. The voice and model names are the API's own Latin identifiers, and Google's refusal line is quoted with `\u0022` escapes inside the JSON rather than
 * with hand-typed quotes, so a reworded needle cannot certify its own misspelling.
 *
 * Deliberate breaks, one per case, and which case reddens:
 *  1. rename `voice` to `preNamedVoice` in [SpeechVoiceName] — case 1 reddens on both the exact body and
 *     the forbidden-name assert; nothing else in this file can see the field name, so the break cannot
 *     hide behind a pass elsewhere;
 *  2. drop `responseModalities` from [speechRequestJson] — case 1 reddens on the exact body;
 *  3. change the parse path from `inlineData` to anything else in [speechAudioOf] — cases 2 and 3
 *     redden, the first on the decoded bytes and the second on the mime type;
 *  4. run the sanction check *after* the status check in [classifySpeechAnswer] — case 7 reddens: the
 *     same 403 body moves from [SpeechResult.Blocked] to [SpeechResult.Rejected], which is the ordering
 *     B-42 and B-49 keep in the chat lane;
 *  5. move the two local guards in [GeminiSpeechClient.synthesize] after the transport call — cases 5
 *     and 6 redden on the call counter, not on the verdict, which is the only way a "no request was
 *     made" promise can be tested at all;
 *  6. swap [classifySpeechTransportFailure]'s verdict for anything but [SpeechResult.Unreachable] —
 *     case 8 reddens: no status arrived, so no stronger claim may be made about the route.
 */
class GeminiSpeechClientTest {

    // ---- fixtures, Latin on purpose -------------------------------------------------------------

    /** Not a real key, never printed, and asserted against only as "did it leak into a URL or a body". */
    private val fakeKey = "test-key-not-a-real-one"

    /** The body the contract measured as HTTP 200, field for field, in the order Gson writes it. */
    private val expectedRequestJson =
        """{"contents":[{"role":"user","parts":[{"text":"two thousand toman"}]}],""" +
            """"generationConfig":{"responseModalities":["AUDIO"],""" +
            """"speechConfig":{"voiceConfig":{"voice":"Kore"}}}}"""

    /** Nine bytes standing in for the measured RIFF/WAVE payload. */
    private val audioBytes = ByteArray(9) { (it + 1).toByte() }

    private val encodedAudio: String = Base64.getEncoder().encodeToString(audioBytes)

    /** Google's own 400 for the rejected field name, quoted exactly as the contract recorded it. */
    private val voiceNameRefusalBody =
        """{"error":{"code":400,"message":"Unknown name \u0022preNamedVoice\u0022 at """ +
            """'generation_config.speech_config.voice_config'.","status":"INVALID_ARGUMENT"}}"""

    private val googleRefusalMessage =
        "Unknown name \"preNamedVoice\" at 'generation_config.speech_config.voice_config'."

    /** The sanction answer, and the only reason this file names a 403 body at all. */
    private val geoSanctionBody =
        """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED"}}"""

    private fun audioBody(data: String = encodedAudio, mimeType: String = "audio/wav"): String =
        """{"candidates":[{"content":{"role":"model","parts":[{"inlineData":{"mimeType":"$mimeType","data":"$data"}}]}}]}"""

    private class RecordingTransport(private val answer: SpeechRawAnswer) : SpeechTransport {
        var calls = 0
        var lastUrl: String? = null
        var lastJson: String? = null

        override suspend fun post(url: String, apiKey: String, json: String): SpeechRawAnswer {
            calls++
            lastUrl = url
            lastJson = json
            return answer
        }
    }

    private fun harness(answer: SpeechRawAnswer): Pair<RecordingTransport, GeminiSpeechClient> {
        val transport = RecordingTransport(answer)
        return transport to GeminiSpeechClient(AppNetworkManager(), transport = transport)
    }

    private val okAudioAnswer: SpeechRawAnswer
        get() = SpeechRawAnswer(httpCode = 200, bodyText = audioBody())

    // ---- 1. the request shape ---------------------------------------------------------------------

    @Test
    fun theRequestBodyIsTheMeasuredShapeAndNeverTheRejectedOldName() {
        val json = speechRequestJson("two thousand toman")

        assertEquals(expectedRequestJson, json)
        assertTrue(json.contains("\"responseModalities\":[\"AUDIO\"]"))
        assertTrue(json.contains("\"speechConfig\""))
        assertTrue(json.contains("\"voiceConfig\""))
        assertTrue(json.contains("\"voice\":\"Kore\""))

        // The name the live endpoint refuses (measured HTTP 400), and the chat lane's own config, which
        // has no business in a voice request.
        assertFalse(json.contains("preNamedVoice"))
        assertFalse(json.contains("temperature"))
        assertFalse(json.contains("maxOutputTokens"))
        assertFalse(json.contains("system_instruction"))

        // A voice change is a different request, and the voice name is the only thing that moves.
        val otherVoice = speechRequestJson("two thousand toman", voice = "Charon")
        assertTrue(otherVoice.contains("\"voice\":\"Charon\""))
        assertFalse(otherVoice.contains("\"voice\":\"Kore\""))
    }

    // ---- 2..4. what an answer means ---------------------------------------------------------------

    @Test
    fun aTwoHundredCarryingInlineDataYieldsTheDecodedBytes() = runTest {
        val (transport, client) = harness(okAudioAnswer)

        val result = client.synthesize(fakeKey, "two thousand toman")

        assertTrue("expected Ready, got $result", result is SpeechResult.Ready)
        val ready = result as SpeechResult.Ready
        assertArrayEquals(audioBytes, ready.wav)
        assertEquals("audio/wav", ready.mimeType)

        // The key rides the header, so it must appear in neither the URL nor the body. The header itself
        // is written by GeminiHttpSpeechTransport and needs a device to see; what this lane can prove on
        // the JVM is that nothing else carried it.
        assertEquals(geminiGenerateContentUrl(SPEECH_MODEL_DEFAULT), transport.lastUrl)
        assertFalse(transport.lastUrl!!.contains("key="))
        assertFalse(transport.lastJson!!.contains(fakeKey))
        assertEquals(1, transport.calls)
    }

    @Test
    fun aTwoHundredWhosePartsCarryOnlyTextYieldsNoAudio() = runTest {
        val textOnlyAnswer = SpeechRawAnswer(
            httpCode = 200,
            bodyText = """{"candidates":[{"content":{"role":"model","parts":[{"text":"two thousand toman"}]}}]}""",
        )
        val (transport, client) = harness(textOnlyAnswer)

        assertEquals(SpeechResult.NoAudio, client.synthesize(fakeKey, "two thousand toman"))
        assertEquals(1, transport.calls)

        // The same verdict for the two other shapes of "Google replied with nothing playable": a body
        // that is not the API's JSON at all, and an audio part whose payload does not decode.
        assertEquals(SpeechResult.NoAudio, classifySpeechAnswer(SpeechRawAnswer(200, "<html>502</html>")))
        assertEquals(
            SpeechResult.NoAudio,
            classifySpeechAnswer(SpeechRawAnswer(200, audioBody(data = "!!!not base64!!!"))),
        )
        assertEquals(SpeechResult.NoAudio, classifySpeechAnswer(SpeechRawAnswer(200, "")))
    }

    @Test
    fun aFourHundredYieldsRejectedCarryingGooglesOwnMessage() = runTest {
        val (transport, client) = harness(SpeechRawAnswer(httpCode = 400, bodyText = voiceNameRefusalBody))

        val result = client.synthesize(fakeKey, "two thousand toman")

        assertTrue("expected Rejected, got $result", result is SpeechResult.Rejected)
        val rejected = result as SpeechResult.Rejected
        assertEquals(400, rejected.code)
        assertEquals(googleRefusalMessage, rejected.detail)
        assertEquals(1, transport.calls)
    }

    // ---- 5..6. the two guards that run before any socket ------------------------------------------

    @Test
    fun blankTextIsNeverPostedToGoogle() = runTest {
        val (transport, client) = harness(okAudioAnswer)

        assertEquals(SpeechResult.NoAudio, client.synthesize(fakeKey, "   "))
        assertEquals(SpeechResult.NoAudio, client.synthesize(fakeKey, ""))
        assertEquals(0, transport.calls)
    }

    @Test
    fun aDeviceWithNoKeyIsNeverAskedToSpendQuota() = runTest {
        val (transport, client) = harness(okAudioAnswer)

        assertEquals(SpeechResult.NoKey, client.synthesize("", "two thousand toman"))
        assertEquals(SpeechResult.NoKey, client.synthesize("   ", "two thousand toman"))
        assertEquals(0, transport.calls)
    }

    // ---- 7..8. failure keeps its own name ---------------------------------------------------------

    @Test
    fun aGeoSanctionBodyIsBlockedBeforeItsStatusCodeIsRead() = runTest {
        val (transport, client) = harness(SpeechRawAnswer(httpCode = 403, bodyText = geoSanctionBody))

        assertEquals(SpeechResult.Blocked, client.synthesize(fakeKey, "two thousand toman"))
        assertEquals(1, transport.calls)

        // The ordering, stated directly: a 403 that names no location is Google refusing this request,
        // and no amount of status code turns it into a sanction.
        assertEquals(
            SpeechResult.Blocked,
            classifySpeechAnswer(SpeechRawAnswer(httpCode = 403, bodyText = geoSanctionBody)),
        )
        val keyRefusal = SpeechRawAnswer(
            httpCode = 403,
            bodyText = """{"error":{"code":403,"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED"}}""",
        )
        val refused = classifySpeechAnswer(keyRefusal)
        assertTrue("expected Rejected, got $refused", refused is SpeechResult.Rejected)
        assertEquals("API key not valid. Please pass a valid API key.", (refused as SpeechResult.Rejected).detail)
    }

    @Test
    fun aFailureWithNoStatusIsUnreachableWhateverTheCauseChainHolds() = runTest {
        val nameLookupFailure = IOException("unable to resolve host")
        val plainConnectFailure = ConnectException(
            "Failed to connect to generativelanguage.googleapis.com/35.201.94.234:443",
        )
        val routeStalled = SocketTimeoutException("timeout")
        val unlabelled = IOException("something happened on the way")

        // No status ever arrived, so the honest answer is only "this call did not reach Google" —
        // the app can no longer observe a name server and may not claim the border from a failure.
        assertEquals(SpeechResult.Unreachable, classifySpeechTransportFailure(nameLookupFailure))
        assertEquals(SpeechResult.Unreachable, classifySpeechTransportFailure(plainConnectFailure))
        assertEquals(SpeechResult.Unreachable, classifySpeechTransportFailure(routeStalled))
        assertEquals(SpeechResult.Unreachable, classifySpeechTransportFailure(unlabelled))

        val (transport, client) = harness(
            SpeechRawAnswer(httpCode = null, bodyText = "", transportFailure = nameLookupFailure)
        )
        assertEquals(SpeechResult.Unreachable, client.synthesize(fakeKey, "two thousand toman"))
        assertEquals(1, transport.calls)
    }

    // ---- 9..10. the quota promise -----------------------------------------------------------------

    @Test
    fun pressingTheSameLineTwiceSpendsTheQuotaOnce() = runTest {
        val (transport, client) = harness(okAudioAnswer)

        val first = client.synthesize(fakeKey, "two thousand toman")
        val second = client.synthesize(fakeKey, "two thousand toman")

        assertEquals(1, transport.calls)
        assertArrayEquals((first as SpeechResult.Ready).wav, (second as SpeechResult.Ready).wav)

        // A different voice, text or model is a different clip: the key carries all three.
        client.synthesize(fakeKey, "two thousand toman", voice = "Charon")
        client.synthesize(fakeKey, "one thousand toman")
        assertEquals(3, transport.calls)

        // A failure is never cached — the next press has to be allowed to try again.
        val failing = harness(SpeechRawAnswer(httpCode = 400, bodyText = voiceNameRefusalBody))
        failing.second.synthesize(fakeKey, "two thousand toman")
        failing.second.synthesize(fakeKey, "two thousand toman")
        assertEquals(2, failing.first.calls)
    }

    @Test
    fun theCacheHoldsThreeClipsAndDropsTheLeastRecentlyUsed() {
        val cache = newSpeechCache()
        fun clip(label: String) = SpeechResult.Ready(byteArrayOf(label[0].code.toByte()), SPEECH_WAV_MIME_TYPE)

        cache["a"] = clip("a")
        cache["b"] = clip("b")
        cache["c"] = clip("c")
        // A read through `get` is what counts as a use; `containsKey` would leave the order untouched.
        assertNotNull(cache["a"])
        cache["d"] = clip("d")

        assertEquals(SPEECH_CACHE_MAX_ENTRIES, cache.size)
        assertTrue(cache.containsKey("a"))
        assertTrue(cache.containsKey("c"))
        assertTrue(cache.containsKey("d"))
        assertFalse("the least recently used line must be the one gone", cache.containsKey("b"))
    }

    // ---- 11. the production wiring must not use the API 26+ decoder on API 24/25 ------------------

    /**
     * minSdk is 24, while the production ViewModel injects the platform decoder [androidBase64Decode]
     * explicitly rather than relying on the pure-Kotlin default codec in [GeminiSpeechClient].
     * MainViewModel cannot be constructed on this host, so the wiring is read from the production
     * source with comment lines dropped: prose describing the fix cannot satisfy it.
     */
    @Test
    fun theViewModelConstructsTheSpeechClientWithTheAndroidBase64Decoder() {
        val code = codeOnly(sourceOf("ui/viewmodel/MainViewModel.kt"))

        assertEquals(
            "MainViewModel must construct exactly one GeminiSpeechClient",
            1,
            countOf(code, "GeminiSpeechClient("),
        )
        assertEquals(
            "MainViewModel must inject the API 24/25-safe decoder instead of the API 26 default",
            1,
            countOf(
                code,
                "GeminiSpeechClient(networkManager, base64Decode = ::androidBase64Decode)",
            ),
        )
    }

    private fun countOf(haystack: String, needle: String): Int = haystack.split(needle).size - 1

    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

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
