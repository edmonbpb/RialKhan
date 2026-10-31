package com.rialkhan.app.data.network

import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionUnavailableReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * TEST_PLAN.md §3.1 and SPEC.md §2.3 — the rule the product lives by: a green box is only allowed
 * when the measured answer really proves the route to Google. These assert the whole table with no
 * socket, so 200 / 400 / 404 / 403-geo / 403-key-json / 403-edge-html / 500 / timeout cannot be
 * folded together again.
 */
class GeminiProbeHonestyTest {

    private val geoBody =
        """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED"}}"""

    private val keyBody =
        """{"error":{"code":403,"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED"}}"""

    /** The documented refusal shape: `ErrorInfo.reason` names the key itself, exactly as the API writes it. */
    private val apiKeyInvalidJsonBody =
        """{"error":{"code":403,"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"API_KEY_INVALID","domain":"googleapis.com"}]}}"""

    private val geoJsonWithReasonBody =
        """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"PERMISSION_DENIED","domain":"googleapis.com"}]}}"""

    /**
     * Google's own quota answer, word for word. The key is named in it only to blame it for having
     * spent too much, so this body refuses the REQUEST and says nothing at all about the key.
     */
    private val quotaBody =
        """{"error":{"code":403,"message":"Quota exceeded for this API key"}}"""

    /**
     * The same quota sentence under `PERMISSION_DENIED` — the shape that used to be genuinely
     * ambiguous: it names the key AND it carries the status the credential arm reads, so both
     * readings matched it and only the order the two were asked in decided the verdict. The
     * credential arm now refuses a spent limit on its own, so this body is not ambiguous any more.
     */
    private val quotaBesidePermissionDeniedBody =
        """{"error":{"code":403,"message":"Quota exceeded for this API key.","status":"PERMISSION_DENIED"}}"""

    /**
     * The body actually measured on a Samsung SM-A155F in Iran with Shecan selected: 403 answered by
     * `Content-Type: text/html; charset=UTF-8` with Google's edge refusal page. The Gemini API layer
     * never wrote this, so it carries no credential information at all.
     */
    private val edgeHtmlBody = """
        <!DOCTYPE html>
        <html lang=en>
        <head>
        <meta charset=utf-8>
        <meta name=viewport content="initial-scale=1, minimum-scale=1, width=device-width">
        <title>Error 403 (Forbidden)!!1</title>
        <style>
        *{margin:0;padding:0}html,code{font:15px/22px arial,sans-serif}
        html{background:#fff;color:#222;padding:15px}
        body{margin:7% auto 0;max-width:390px;min-height:180px;padding:30px 0 15px}
        </style>
        <link rel="shortcut icon" href="//www.google.com/favicon.ico">
        </head>
        <body>
        <p><b>403.</b> <ins>That's an error.</ins></p>
        <p>Your client does not have permission to get URL <code>/v1beta/models</code> from this
        server.  <ins>That's all we know.</ins></p>
        </body>
        </html>
        """.trimIndent()

    private val measured = 873L

    // ---- guard needles, written as escapes ------------------------------------------------------
    // Write/Edit can restyle Persian silently, and a hand-typed needle certifies its own misspelling,
    // so these codepoints were read off AppNetworkManager.kt on disk instead of being retyped here.

    /** The sanction claim, allowed only in the red sanction bucket. */
    private val activeSanctionClaimFa = "\u062a\u062d\u0631\u06cc\u0645 \u0641\u0639\u0627\u0644"

    /** The route-open claim. */
    private val routeOpenClaimFa = "\u0645\u0633\u06cc\u0631 \u0628\u0627\u0632"

    /** The refused-key claim. */
    private val keyRefusedClaimFa = "\u06a9\u0644\u06cc\u062f \u0631\u062f \u0634\u062f\u0647 \u0627\u0633\u062a"

    /** The sentence's statement that the API layer never answered. */
    private val notFromApiLayerFa = "\u0646\u0631\u0633\u06cc\u062f\u0647 \u0627\u0633\u062a"

    /** B-42 — the one action row B-42 asks this sentence to name, carried as codepoints sliced off production. */
    private val tunnelActionFa = "\u0627\u06af\u0631\u0020\u0641\u06cc\u0644\u062a\u0631\u0634\u06a9\u0646\u0020\u0631\u0648\u0634\u0646\u0020\u0627\u0633\u062a\u0020\u062e\u0631\u0648\u062c\u06cc\u0650\u0020\u0622\u0646\u0020\u0631\u0627\u0020\u0639\u0648\u0636\u0020\u06a9\u0646"

    /** Connectivity is not proven. */
    private val connectivityNotProvenFa = "\u0627\u062b\u0628\u0627\u062a \u0646\u0634\u062f\u0647"

    /** The one clause the shared "the request itself was refused" sentence is built from. */
    private val requestRejectedClaimFa =
        "\u06af\u0648\u06af\u0644 \u062f\u0631\u062e\u0648\u0627\u0633\u062a \u0631\u0627 \u0631\u062f \u06a9\u0631\u062f " +
            "\u0648 \u0627\u06cc\u0646 \u0647\u06cc\u0686\u200c\u06a9\u062f\u0627\u0645 \u0627\u0632 \u06a9\u062f\u0647\u0627\u06cc " +
            "\u0645\u062f\u0631\u06a9\u0650 \u0645\u0633\u06cc\u0631 \u0628\u0627\u0632 \u0646\u06cc\u0633\u062a"

    /**
     * The one word the shared sentence opens with, before the code it measured, so that token is the
     * only thing allowed to differ between the same refusal arriving as a 403 and as a 429.
     */
    private val measuredCodeWordFa = "\u06a9\u062f "

    // ---- the four statuses the spec allows to be green ------------------------------------

    @Test
    fun twoHundredProvesTheRouteAndReportsTheMeasuredLatency() {
        val status = classifyGeminiProbe(200, """{"models":[]}""", measured)
        assertTrue(status is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.ModelsListed, (status as GeminiHealthStatus.Connected).verdict)
        assertEquals(measured, status.latencyMs)
    }

    @Test
    fun fourHundredMeansTheRequestReachedGeminiWithoutAKeyArgument() {
        val status = classifyGeminiProbe(400, keyBody, measured) as GeminiHealthStatus.Connected
        assertEquals(GeminiProbeVerdict.RouteOpenMissingArgument, status.verdict)
        assertEquals(measured, status.latencyMs)
    }

    @Test
    fun fourOhFourIsItsOwnRouteOpenBucketAndNotTheMissingArgumentOne() {
        val fourOhFour = classifyGeminiProbe(404, "", measured) as GeminiHealthStatus.Connected
        assertEquals(GeminiProbeVerdict.RouteOpenUnknownPath, fourOhFour.verdict)
        assertTrue(fourOhFour.message.contains("۴۰۴"))
    }

    /** A 403 that names the key and no place is route evidence, but the message must not claim the key works. */
    @Test
    fun keyFourHundredAndThreeIsRouteOpenAndNeverASanction() {
        val status = classifyGeminiProbe(403, keyBody, measured)
        assertTrue(status is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.RouteOpenKeyRefused, (status as GeminiHealthStatus.Connected).verdict)
        assertFalse(status.message.contains("تحریم فعال"))
    }

    // ---- the geographic block: red, with the real milliseconds -----------------------------

    @Test
    fun geoFourHundredAndThreeIsBlockedWithTheMeasuredLatency() {
        val status = classifyGeminiProbe(403, geoBody, measured)
        assertTrue("a geo block must never be green", status is GeminiHealthStatus.SanctionBlocked)
        status as GeminiHealthStatus.SanctionBlocked
        assertEquals(403, status.httpCode)
        assertEquals(measured, status.latencyMs)
        assertEquals(GeminiProbeVerdict.GeoSanctioned, status.verdict)
        assertTrue(status.message.contains("تحریم"))
        assertTrue("the banner only prints the message, so the latency has to be inside it", status.message.contains("${measured}ms"))
    }

    /** An unreadable 403 body may not be *invented* as a sanction — nor as a refused key. */
    @Test
    fun emptyFourHundredAndThreeBodyIsNotGuessedAsASanction() {
        val status = classifyGeminiProbe(403, "", measured)
        assertTrue("an empty body proves no sanction", status !is GeminiHealthStatus.SanctionBlocked)
        assertTrue("an empty body proves no refused key either", status !is GeminiHealthStatus.Connected)
    }

    /**
     * Google writes every model refusal as `projects/p/locations/global/publishers/google/models/…`,
     * so a bare "location" next to PERMISSION_DENIED must not light the red sanction box.
     */
    @Test
    fun aResourcePathMentioningLocationsIsNotReadAsASanction() {
        val refused = """{"error":{"code":403,"message":"403 Publisher Model `projects/p/locations/global/publishers/google/models/gemini-2.5-flash` was not found or your project does not have access to it.","status":"PERMISSION_DENIED"}}"""
        assertFalse(isGeoSanctionResponse(refused))
        val status = classifyGeminiProbe(403, refused, measured)
        assertTrue(status is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.RouteOpenKeyRefused, (status as GeminiHealthStatus.Connected).verdict)
    }

    /** The sanction wording that really does point at the caller still lands in red. */
    @Test
    fun aPermissionDeniedAimedAtTheCallersCountryIsStillASanction() {
        val body = """{"error":{"message":"This method is not available from your country.","status":"PERMISSION_DENIED"}}"""
        assertTrue(isGeoSanctionResponse(body))
        assertTrue(classifyGeminiProbe(403, body, measured) is GeminiHealthStatus.SanctionBlocked)
    }

    // ---- a 403 written by Google's edge instead of the Gemini API layer -------------------------

    /** The measured SM-A155F body: 403 + `text/html`. Neither "the key was refused" nor a sanction. */
    @Test
    fun aGoogleEdgeHtmlPageUnder403IsNeitherKeyRefusedNorASanction() {
        val status = classifyGeminiProbe(403, edgeHtmlBody, measured)
        assertTrue("an edge page must never be shown as connected", status !is GeminiHealthStatus.Connected)
        assertTrue("an edge page may not be invented as a sanction either", status !is GeminiHealthStatus.SanctionBlocked)
        status as GeminiHealthStatus.Error
        assertEquals(GeminiProbeVerdict.UnattributableRefusal, status.verdict)
        assertEquals(measured, status.latencyMs)
        assertFalse(isGeoSanctionResponse(edgeHtmlBody))
        assertFalse(isGeminiCredentialRefusal(edgeHtmlBody))
    }

    /** An empty 403 body says nothing at all, so it is its own non-green outcome. */
    @Test
    fun anEmptyBodyUnder403IsIndeterminateAndNotRouteEvidence() {
        val status = classifyGeminiProbe(403, "", measured) as GeminiHealthStatus.Error
        assertEquals(GeminiProbeVerdict.UnattributableRefusal, status.verdict)
    }

    @Test
    fun aGarbageBodyUnder403IsIndeterminateToo() {
        listOf(
            "403 Forbidden",
            "<html><body>blocked</body></html>",
            """{"models":[]}""",
            "   ",
            """{"error":null}""",
        )
            .forEach { body ->
                val status = classifyGeminiProbe(403, body, measured)
                assertTrue("[$body] must not be green", status !is GeminiHealthStatus.Connected)
                assertEquals(GeminiProbeVerdict.UnattributableRefusal, (status as GeminiHealthStatus.Error).verdict)
            }
    }

    /** A documented `API_KEY_INVALID` error is still the API speaking, so the route stays proven. */
    @Test
    fun aDocumentedApiKeyInvalidJsonErrorUnder403StaysRouteEvidence() {
        assertTrue(isGeminiApiJsonErrorBody(apiKeyInvalidJsonBody))
        assertTrue(isGeminiCredentialRefusal(apiKeyInvalidJsonBody))
        val status = classifyGeminiProbe(403, apiKeyInvalidJsonBody, measured)
        assertTrue(status is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.RouteOpenKeyRefused, (status as GeminiHealthStatus.Connected).verdict)
        assertFalse(status.message.contains(activeSanctionClaimFa))
    }

    /** The same `details` array carrying a region message stays red, sanction bucket unchanged. */
    @Test
    fun aDocumentedUserLocationJsonErrorUnder403StaysSanctioned() {
        val status = classifyGeminiProbe(403, geoJsonWithReasonBody, measured)
        assertTrue("a region named by the API is still a block", status is GeminiHealthStatus.SanctionBlocked)
        assertEquals(GeminiProbeVerdict.GeoSanctioned, (status as GeminiHealthStatus.SanctionBlocked).verdict)
        assertFalse(isGeminiCredentialRefusal(geoJsonWithReasonBody))
    }

    // ---- a spent limit refuses the request, not the user's key --------------------------------

    /**
     * `Quota exceeded for this API key` names the key and nothing else, so a classifier that reads
     * "the key" without reading "why" paints a valid, merely exhausted key red as a rejected
     * credential — and says so in the green "the route is open, only the key was refused" wording.
     * The sentence it must print instead is the one a 429 already prints, with only the code changed.
     */
    @Test
    fun aQuotaFourOhThreeIsARejectedRequestAndNotAConnectedRoute() {
        val quota = classifyGeminiProbe(403, quotaBody, measured)

        assertTrue("a spent limit is not a working connection", quota !is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.RequestRejected, verdictOf(quota))

        val error = quota as GeminiHealthStatus.Error
        assertEquals(measured, error.latencyMs)
        assertFalse(
            "the sentence must not blame the key the user owns, got: ${error.message}",
            error.message.contains(keyRefusedClaimFa),
        )
        assertTrue(
            "the sentence must say the request itself was rejected, got: ${error.message}",
            error.message.contains(requestRejectedClaimFa),
        )
        assertTrue(
            "and it must keep the connectivity disclaimer, got: ${error.message}",
            error.message.contains(connectivityNotProvenFa),
        )

        val tooManyRequests = classifyGeminiProbe(429, "", measured) as GeminiHealthStatus.Error
        assertTrue(
            "the quota sentence must open with the code it measured, got: ${quota.message}",
            quota.message.startsWith(measuredCodeWordFa + "403: "),
        )
        assertTrue(
            "the 429 sentence must open with the code it measured, got: ${tooManyRequests.message}",
            tooManyRequests.message.startsWith(measuredCodeWordFa + "429: "),
        )
        assertEquals(
            "the quota 403 must print the very sentence a 429 prints, with only the code changed",
            tooManyRequests.message.substringAfter(measuredCodeWordFa + "429: "),
            quota.message.substringAfter(measuredCodeWordFa + "403: "),
        )
    }

    /**
     * The quota wording may not earn the refused-key verdict on its own. The key quoted in this
     * sentence is the valid one; the request is what was refused.
     */
    @Test
    fun aQuotaBodyIsNeverReadAsACredentialRefusal() {
        assertTrue(isGeminiApiJsonErrorBody(quotaBody))
        assertTrue(isGeminiQuotaRefusal(quotaBody))
        assertFalse(
            "a spent limit does not prove the key was refused",
            isGeminiCredentialRefusal(quotaBody),
        )
    }

    /**
     * The body that used to slip through, because Google's own wording carries `PERMISSION_DENIED`
     * beside the quota message and both readings matched it, leaving only the call order to decide.
     * [isGeminiCredentialRefusal] now refuses a spent limit on its own, so this case proves both
     * halves: asked on its own, the credential reading still says no, and the verdict below is
     * therefore the same whichever order the two are asked in.
     */
    @Test
    fun aQuotaSentenceBesidePermissionDeniedIsRefusedByTheCredentialReadingOnItsOwn() {
        assertTrue(isGeminiQuotaRefusal(quotaBesidePermissionDeniedBody))
        assertFalse(
            "the credential reading must refuse a spent limit by itself, or the verdict below is only " +
                "true because of the order the two are asked in",
            isGeminiCredentialRefusal(quotaBesidePermissionDeniedBody),
        )

        val status = classifyGeminiProbe(403, quotaBesidePermissionDeniedBody, measured)

        assertTrue("a spent limit is not a working connection", status !is GeminiHealthStatus.Connected)
        assertEquals(GeminiProbeVerdict.RequestRejected, verdictOf(status))
        assertFalse(
            "the sentence must not blame the key the user owns, got: ${(status as GeminiHealthStatus.Error).message}",
            status.message.contains(keyRefusedClaimFa),
        )
    }

    /** Only a body the API layer wrote can be read as a credential refusal — shape, not vocabulary. */
    @Test
    fun onlyADocumentedJsonErrorBodyCanEverLookLikeACredentialRefusal() {
        assertTrue(isGeminiApiJsonErrorBody(keyBody))
        assertTrue(isGeminiApiJsonErrorBody(apiKeyInvalidJsonBody))
        assertFalse(isGeminiApiJsonErrorBody(edgeHtmlBody))
        assertFalse(isGeminiApiJsonErrorBody(""))
        assertFalse(isGeminiApiJsonErrorBody("403 Forbidden"))
        assertFalse(isGeminiCredentialRefusal(""))
        assertFalse(isGeminiCredentialRefusal(edgeHtmlBody))
        assertFalse(isGeminiCredentialRefusal(geoBody))
    }

    /**
     * B-42 retargeted this guard: the sentence has to name what was seen AND the one action the
     * measurement showed works, while still refusing the conclusions such a body cannot support.
     * Needles are escapes read off AppNetworkManager.kt, never retyped here.
     */
    @Test
    fun theIndeterminateWordingRefusesBothClaims() {
        val message = (classifyGeminiProbe(403, edgeHtmlBody, measured) as GeminiHealthStatus.Error).message
        assertTrue("must say the API layer never answered", message.contains(notFromApiLayerFa))
        assertTrue("B-42: a refusal the user cannot act on is not a refusal; the sentence must name the tunnel the measurement showed working", message.contains(tunnelActionFa))
        assertTrue("must keep the connectivity disclaimer", message.contains(connectivityNotProvenFa))
        assertFalse("must not claim an open route", message.contains(routeOpenClaimFa))
        assertFalse("must not claim a refused key", message.contains(keyRefusedClaimFa))
        assertFalse("must not claim an active sanction", message.contains(activeSanctionClaimFa))
    }

    /** One sentence, two call sites: the probe must use the shared helper verbatim. */
    @Test
    fun theProbeWordingIsTheSharedSentenceVerbatim() {
        val message = (classifyGeminiProbe(403, edgeHtmlBody, measured) as GeminiHealthStatus.Error).message
        val bare = geminiRefusalOutsideApiLayerFa(403, "")
        assertTrue(message.startsWith(bare.substringBefore("(")))
        assertTrue(message.endsWith(bare.substringAfter(")")))
    }

    /** The chat path shares the structural gate, so an edge page cannot be laundered into a model swap. */
    @Test
    fun theChatPathRefusesToReadAnEdgePageAsAModelProblem() {
        assertFalse(isModelUnavailableResponse(403, edgeHtmlBody, "gemini-2.5-flash"))
        assertFalse(isModelUnavailableResponse(400, edgeHtmlBody, "gemini-2.5-flash"))
    }

    // ---- everything else says connectivity is NOT proven -----------------------------------

    @Test
    fun everyServerErrorIsRedAndNamesTheCodeItMeasured() {
        listOf(500, 502, 503, 504, 599).forEach { code ->
            val status = classifyGeminiProbe(code, "bad gateway", measured)
            assertTrue("$code must not be green", status is GeminiHealthStatus.Error)
            status as GeminiHealthStatus.Error
            assertEquals(GeminiProbeVerdict.ServerRefusal, status.verdict)
            assertEquals(measured, status.latencyMs)
            assertTrue(status.message.contains("اثبات نشده"))
        }
    }

    @Test
    fun otherClientErrorsGetTheirOwnBucket() {
        listOf(401, 402, 405, 408, 409, 413, 429, 451).forEach { code ->
            val status = classifyGeminiProbe(code, "", measured)
            assertTrue("$code must not be green", status is GeminiHealthStatus.Error)
            assertEquals(GeminiProbeVerdict.RequestRejected, (status as GeminiHealthStatus.Error).verdict)
        }
    }

    @Test
    fun redirectsAndUnknownStatusesAreNeitherGreenNorSilent() {
        listOf(100, 204, 301, 302, 600).forEach { code ->
            val status = classifyGeminiProbe(code, "", measured)
            assertTrue("$code must not be green", status is GeminiHealthStatus.Error)
            assertEquals(GeminiProbeVerdict.UnexpectedStatus, (status as GeminiHealthStatus.Error).verdict)
        }
    }

    /**
     * The one-line honesty gate: green exists only for the four statuses SPEC.md names — and the 403
     * of them only when its body is the JSON error the Gemini API layer itself writes. Measured
     * against both bodies, because a 403 from Google's edge is no longer route evidence.
     */
    @Test
    fun onlyTheDocumentedStatusesCanEverBeGreen() {
        val greenWithApiErrorBody = setOf(200, 400, 403, 404)
        val greenWithEdgePageBody = setOf(200, 400, 404)
        for (code in 100..599) {
            val fromApiError = classifyGeminiProbe(code, keyBody, measured) is GeminiHealthStatus.Connected
            val fromEdgePage = classifyGeminiProbe(code, edgeHtmlBody, measured) is GeminiHealthStatus.Connected
            assertEquals(
                "$code with a documented JSON error body",
                code in greenWithApiErrorBody,
                fromApiError,
            )
            assertEquals(
                "$code with a Google edge HTML page body",
                code in greenWithEdgePageBody,
                fromEdgePage,
            )
        }
    }

    @Test
    fun theSevenProbeOutcomesLandInSevenDifferentBuckets() {
        val verdicts = listOf(
            classifyGeminiProbe(200, "", measured),
            classifyGeminiProbe(400, "", measured),
            classifyGeminiProbe(404, "", measured),
            classifyGeminiProbe(403, geoBody, measured),
            classifyGeminiProbe(403, keyBody, measured),
            classifyGeminiProbe(500, "", measured),
            classifyGeminiProbeFailure(SocketTimeoutException("timeout"), measured),
        ).map { verdictOf(it) }

        assertEquals("each outcome needs its own verdict", 7, verdicts.distinct().size)
    }

    // ---- failures that never produced a status ---------------------------------------------

    @Test
    fun timeoutIsReportedAsATimeoutNotAsSuccess() {
        val status = classifyGeminiProbeFailure(SocketTimeoutException("read timed out"), measured)
        status as GeminiHealthStatus.Error
        assertEquals(GeminiProbeVerdict.TimedOut, status.verdict)
        assertEquals(measured, status.latencyMs)
        assertTrue(status.message.contains("مهلت زمانی"))
        assertTrue(status.message.contains("اثبات نشده"))
    }

    @Test
    fun dnsFailureNamesDnsAndNotTheGeminiServer() {
        val error = UnknownHostException("Unable to resolve host \"generativelanguage.googleapis.com\": No address associated with hostname")
        val status = classifyGeminiProbeFailure(error, 12L) as GeminiHealthStatus.Error
        assertEquals(GeminiProbeVerdict.DnsResolutionFailed, status.verdict)
        assertTrue(status.message.contains("دی‌ان‌اس"))
    }

    @Test
    fun connectRefusalAndTlsFailureKeepDistinctVerdicts() {
        assertEquals(
            GeminiProbeVerdict.ConnectionFailed,
            classifyProbeFailure(ConnectException("Failed to connect to server")),
        )
        assertEquals(GeminiProbeVerdict.TlsFailed, classifyProbeFailure(SSLException("handshake failed")))
    }

    /** OkHttp wraps the real reason; the cause chain has to be walked before giving up. */
    @Test
    fun theRealReasonIsFoundInsideTheWrapperException() {
        val wrapped = RuntimeException("Request failed", SocketTimeoutException("timeout"))
        assertEquals(GeminiProbeVerdict.TimedOut, classifyProbeFailure(wrapped))
        val byMessage = RuntimeException("java.net.UnknownHostException: unable to resolve host")
        assertEquals(GeminiProbeVerdict.DnsResolutionFailed, classifyProbeFailure(byMessage))
        assertEquals(GeminiProbeVerdict.TransportError, classifyProbeFailure(IllegalStateException("?")))
    }

    /**
     * B-78 — one exception, both classifiers, one verdict family. Production's resolver throws a plain
     * IOException whose message is `AntiSanctionDns.dnsFailureMessage(...)` (the branch reached today,
     * with `port443Reachable` left null), and that message carries only this app's own Persian headline
     * plus a list of server IPs. The classifier above knew only the device's English phrases, so the
     * health card filed that exception as a generic transport error while the vision path below already
     * called the very same exception resolver silence — two verdicts for one exception, and the generic
     * one is what chooses whether the card offers the "change your route" action. Nothing here types
     * user-facing text: the message is composed by the production composer and the headline it is built
     * from is referenced by constant, never copied.
     */
    @Test
    fun oneResolverExceptionIsResolverSilenceForBothClassifiers() {
        val resolverFailure = IOException(AntiSanctionDns.dnsFailureMessage(listOf("178.22.122.100")))
        val message = resolverFailure.message!!

        // The witness is really in the message, so the two verdicts below are not earned by some other
        // half of the sentence.
        assertTrue(
            "the message production throws carries this app's own resolver headline",
            message.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )

        assertEquals(GeminiProbeVerdict.DnsResolutionFailed, classifyProbeFailure(resolverFailure))
        assertEquals(VisionUnavailableReason.DnsBlocked, ReceiptVisionScanner.classifyVisionFailure(message, false))

        val card = classifyGeminiProbeFailure(resolverFailure, 2500L) as GeminiHealthStatus.Error
        assertEquals(
            "the health card verdict is resolver silence, not the generic transport error",
            GeminiProbeVerdict.DnsResolutionFailed,
            card.verdict,
        )
        assertTrue(
            "and the card text is labelled with that verdict's own official label",
            card.message.startsWith(probeFailureLabelFa(GeminiProbeVerdict.DnsResolutionFailed)),
        )

        // Not decoration: strip the headline out of the very same message and neither classifier calls it
        // resolver silence any more, so the agreement above cannot be reached without that needle.
        val withoutHeadline = message.replace(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA, "")
        assertNotEquals(
            "the rest of the sentence alone is not resolver silence for the probe classifier",
            GeminiProbeVerdict.DnsResolutionFailed,
            classifyProbeFailure(IOException(withoutHeadline)),
        )
        assertNotEquals(
            "and not resolver silence for the vision classifier either",
            VisionUnavailableReason.DnsBlocked,
            ReceiptVisionScanner.classifyVisionFailure(withoutHeadline, false),
        )
    }

    @Test
    fun everyVerdictHasItsOwnPersianLabel() {
        val labels = GeminiProbeVerdict.entries.map { probeFailureLabelFa(it) }
        assertEquals(GeminiProbeVerdict.entries.size, labels.size)
        assertTrue("labels must be distinct", labels.distinct().size == labels.size)
        assertTrue("labels must not be empty", labels.all { it.isNotBlank() })
    }

    /**
     * A-1 گام ۲ — the page this workstation really got back on 2026-10-05: `curl` to the keyless
     * public endpoint `https://www.googleapis.com/oauth2/v1/certs` answered 403 with `text/html` and
     * Google's own "That's all we know" page. The verdict alone could only say the body was not
     * Gemini's; the witness line is what tells whoever holds the phone which layer actually answered.
     */
    @Test
    fun theUnattributableRefusalCarriesTheContentTypeAndTheBodyHead() {
        val edgeHtml = """
            <!DOCTYPE html>
            <html lang=en>
            <title>Error 403 (Forbidden)!!1</title>
            <p><b>403.</b> <ins>That’s an error.</ins>
            <p>Your client does not have permission to get URL <code>/oauth2/v1/certs</code>
            from this server.  <ins>That’s all we know.</ins>
        """.trimIndent()

        val status = classifyGeminiProbe(
            code = 403,
            body = edgeHtml,
            latencyMs = 611L,
            contentType = "text/html; charset=UTF-8",
        ) as GeminiHealthStatus.Error

        assertEquals(GeminiProbeVerdict.UnattributableRefusal, status.verdict)
        assertTrue("content-type must reach the screen", status.message.contains("text/html"))
        assertTrue(status.message.contains("JSON نیست"))
        assertTrue("the body itself must be quoted", status.message.contains("Forbidden"))
    }

    @Test
    fun theWitnessIsCappedAndNeverClaimsJsonItDidNotSee() {
        val witness = probeWitnessFa(403, "text/html; charset=UTF-8", "a".repeat(4000))

        assertTrue("head is capped, got ${witness.length}", witness.length < 400)
        assertTrue(witness.contains("JSON نیست"))
    }

    @Test
    fun aRealGeminiJsonBodyIsReportedAsJson() {
        val witness = probeWitnessFa(403, "application/json; charset=UTF-8", """{"error":{"code":403}}""")

        assertTrue(witness.contains("بدنه JSON است"))
        assertTrue(witness.contains("application/json"))
    }

    @Test
    fun aMissingContentTypeAndAnEmptyBodyAreStatedAsMissing() {
        val witness = probeWitnessFa(403, null, "   ")

        assertTrue(witness.contains("فرستاده نشد"))
        assertFalse("no body means no quoted head", witness.contains("نویسهٔ اول"))
    }

    private fun verdictOf(status: GeminiHealthStatus): GeminiProbeVerdict = when (status) {
        is GeminiHealthStatus.Connected -> status.verdict
        is GeminiHealthStatus.SanctionBlocked -> status.verdict
        is GeminiHealthStatus.Error -> status.verdict
        GeminiHealthStatus.Idle -> GeminiProbeVerdict.TransportError
        GeminiHealthStatus.Checking -> GeminiProbeVerdict.TransportError
        is GeminiHealthStatus.NoKeyToTest -> GeminiProbeVerdict.TransportError
    }
}
