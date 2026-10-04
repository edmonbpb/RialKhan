package com.rialkhan.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * TEST_PLAN.md §3.1 and SPEC.md §2.3 — the rule the product lives by: a green box is only allowed
 * when the measured answer really proves the route to Google. These assert the whole table with no
 * socket, so 200 / 400 / 404 / 403-geo / 403-key / 500 / timeout cannot be folded together again.
 */
class GeminiProbeHonestyTest {

    private val geoBody =
        """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED"}}"""

    private val keyBody =
        """{"error":{"code":403,"message":"API key not valid. Please pass a valid API key.","status":"PERMISSION_DENIED"}}"""

    private val measured = 873L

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

    /** An unreadable 403 body may not be *invented* as a sanction either — it stays what was seen. */
    @Test
    fun emptyFourHundredAndThreeBodyIsNotGuessedAsASanction() {
        assertTrue(classifyGeminiProbe(403, "", measured) is GeminiHealthStatus.Connected)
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

    /** The one-line honesty gate: green exists only for the four statuses SPEC.md names. */
    @Test
    fun onlyTheDocumentedStatusesCanEverBeGreen() {
        val allowedGreen = setOf(200, 400, 403, 404)
        for (code in 100..599) {
            val green = classifyGeminiProbe(code, "", measured) is GeminiHealthStatus.Connected
            if (code in allowedGreen) {
                assertTrue("$code should prove the route", green)
            } else {
                assertFalse("$code must never be shown as connected", green)
            }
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

    @Test
    fun everyVerdictHasItsOwnPersianLabel() {
        val labels = GeminiProbeVerdict.entries.map { probeFailureLabelFa(it) }
        assertEquals(GeminiProbeVerdict.entries.size, labels.size)
        assertTrue("labels must be distinct", labels.distinct().size == labels.size)
        assertTrue("labels must not be empty", labels.all { it.isNotBlank() })
    }

    private fun verdictOf(status: GeminiHealthStatus): GeminiProbeVerdict = when (status) {
        is GeminiHealthStatus.Connected -> status.verdict
        is GeminiHealthStatus.SanctionBlocked -> status.verdict
        is GeminiHealthStatus.Error -> status.verdict
        GeminiHealthStatus.Idle -> GeminiProbeVerdict.TransportError
        GeminiHealthStatus.Checking -> GeminiProbeVerdict.TransportError
    }
}
