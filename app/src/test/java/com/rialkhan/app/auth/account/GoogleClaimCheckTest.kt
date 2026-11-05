package com.rialkhan.app.auth.account

import com.rialkhan.app.auth.Rfc4648Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4, JVM, no Firebase and no device: the five claim checks of `GoogleClaimChecks.kt`, each pinned
 * against a JWT built inside this test.
 *
 * The token is built here rather than pasted, and that is the point: a pasted token would pin whatever
 * Google happened to sign once, while a token assembled from a header, a claim set and a signature segment
 * lets each of the five checks be driven to failure by changing exactly the one field it reads. The
 * signature segment is a placeholder string and the tests never look at it — the contract's own rule is that
 * the signature is NOT verified on the device, and a test that "checked" it would be asserting something the
 * app does not do.
 *
 * The sentences that the app really shows are never retyped: each is referenced by its production constant
 * ([TOKEN_EXPIRED_FA] and its four siblings), so a sentence that drifted in `GoogleClaimChecks.kt` would move
 * with the test rather than silently stop matching it.
 */
class GoogleClaimCheckTest {

    // ================================================================
    // the nonce: SHA-256 of a fresh UUID, hex
    // ================================================================

    @Test
    fun theNonceIsTheSha256OfTheUuidAsHex() {
        // The contract fixes the shape, so the mapping is pinned by value rather than described: this is the
        // SHA-256 of the uuid below, computed independently as the JDK would compute it.
        val uuid = "3f2504e0-4f89-11d3-9a0c-0305e82c3301"

        val nonce = googleNonceFrom(uuid)

        assertEquals("sha256 of the uuid's own bytes, hex", EXPECTED_NONCE, nonce)
        assertEquals("hex is 64 characters", 64, nonce.length)
        assertTrue("hex is lowercase hex only", nonce.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun twoFreshNoncesDifferSoAReplayCarriesAStaleOne() {
        // The reason the nonce is per-request: a token minted for one request must not answer the next.
        val first = freshGoogleNonce()
        val second = freshGoogleNonce()

        assertNotEquals("two fresh nonces must not collide", first, second)
        assertEquals(64, first.length)
    }

    // ================================================================
    // the five checks, one test per claim
    // ================================================================

    @Test
    fun aTokenThatPassesAllFiveChecksIsAccepted() {
        val token = jwtOf(claims = baseClaims(), nonce = NONCE)

        val judged = judgeGoogleToken(token, NONCE, AUDIENCE, NOW)

        assertEquals(GoogleClaimCheck.Ok, judged)
    }

    @Test
    fun anExpiredTokenIsRefusedWithItsOwnSentence() {
        val expired = jwtOf(claims = baseClaims(exp = NOW - 1), nonce = NONCE)

        val judged = judgeGoogleToken(expired, NONCE, AUDIENCE, NOW)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_EXPIRED_FA), judged)
    }

    @Test
    fun aTokenThatExpiresExactlyNowIsAlreadyRefused() {
        // `exp <= now` is expired, not valid-for-one-more-second: the boundary is pinned so a clock that
        // agrees to the second still cannot admit a token whose own second has passed.
        val atTheEdge = jwtOf(claims = baseClaims(exp = NOW), nonce = NONCE)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_EXPIRED_FA), judgeGoogleToken(atTheEdge, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun aTokenWithNoExpiryAtAllIsRefused() {
        // A missing `exp` is not "no expiry": a token with no clock has nothing this device can check.
        val noExp = jwtOf(claims = baseClaims().apply { remove("exp") }, nonce = NONCE)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_EXPIRED_FA), judgeGoogleToken(noExp, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun aTokenForAnotherAudienceIsRefused() {
        val otherApp = jwtOf(claims = baseClaims(aud = "another-client.apps.googleusercontent.com"), nonce = NONCE)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_WRONG_AUDIENCE_FA),
            judgeGoogleToken(otherApp, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun anAudienceArrayIsReadTheWayTheSpecAllowsIt() {
        // `aud` may be a string or an array; the expected id anywhere in the array is a pass.
        val arrayAud = jwtOf(claims = baseClaims(aud = listOf("someone-else", AUDIENCE)), nonce = NONCE)

        assertEquals(GoogleClaimCheck.Ok, judgeGoogleToken(arrayAud, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun aTokenFromAnotherIssuerIsRefused() {
        val notGoogle = jwtOf(claims = baseClaims(iss = "https://evil.example.com"), nonce = NONCE)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_WRONG_ISSUER_FA),
            judgeGoogleToken(notGoogle, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun bothSpellingsOfGooglesIssuerAreAccepted() {
        // Google signs under either spelling of its own name; both are Google and both must pass.
        for (issuer in listOf("https://accounts.google.com", "accounts.google.com")) {
            val token = jwtOf(claims = baseClaims(iss = issuer), nonce = NONCE)
            assertEquals("issuer '$issuer' must be accepted", GoogleClaimCheck.Ok,
                judgeGoogleToken(token, NONCE, AUDIENCE, NOW))
        }
    }

    @Test
    fun aTokenAnsweringADifferentNonceIsRefused() {
        val replay = jwtOf(claims = baseClaims(), nonce = "a-nonce-from-another-request")

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_NONCE_MISMATCH_FA),
            judgeGoogleToken(replay, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun aTokenWithNoNonceIsRefused() {
        // Absent is not "matches nothing to check": the check exists to bind the token to THIS request, and a
        // token carrying no nonce is bound to no request at all.
        val noNonce = jwtOf(claims = baseClaims(), nonce = null)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_NONCE_MISMATCH_FA),
            judgeGoogleToken(noNonce, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun aTokenNamingNoAddressIsRefused() {
        for (blank in listOf(null, "", "   ")) {
            val noEmail = jwtOf(claims = baseClaims(email = blank), nonce = NONCE)
            assertEquals("a blank address ($blank) must be refused",
                GoogleClaimCheck.Rejected(TOKEN_NO_EMAIL_FA),
                judgeGoogleToken(noEmail, NONCE, AUDIENCE, NOW))
        }
    }

    @Test
    fun theEarliestFailureIsTheOneReported() {
        // A token wrong in two ways answers for the FIRST claim the contract names, so the sentence shown is
        // about the earliest thing that was wrong rather than a race between five readings.
        val doublyWrong = jwtOf(claims = baseClaims(exp = NOW - 1, iss = "https://evil.example.com"), nonce = NONCE)

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_EXPIRED_FA),
            judgeGoogleToken(doublyWrong, NONCE, AUDIENCE, NOW))
    }

    // ================================================================
    // reading a token that is not a token
    // ================================================================

    @Test
    fun aTokenThatIsNotAJwtIsRefusedRatherThanCrashing() {
        for (junk in listOf(null, "", "not-a-jwt", "only.two", "a.b.c.d.e", "x.!!!not-base64!!!.y")) {
            val judged = judgeGoogleToken(junk, NONCE, AUDIENCE, NOW)
            assertTrue("junk token ($junk) must be a refusal", judged is GoogleClaimCheck.Rejected)
            assertEquals(TOKEN_UNREADABLE_FA, (judged as GoogleClaimCheck.Rejected).messageFa)
        }
    }

    @Test
    fun aWellFormedHeaderButUnparsableClaimsBodyIsRefused() {
        // Segment count and base64 are right, the decoded middle is not JSON: still a refusal, not a throw.
        val notJson = "eyJhbGciOiJSUzI1NiJ9." + base64UrlEncode("this is not json") + ".signature"

        assertEquals(GoogleClaimCheck.Rejected(TOKEN_UNREADABLE_FA),
            judgeGoogleToken(notJson, NONCE, AUDIENCE, NOW))
    }

    @Test
    fun theReaderTakesTheFiveFieldsAndIgnoresTheRest() {
        val claims = readGoogleTokenClaims(jwtOf(claims = baseClaims(), nonce = NONCE))

        assertEquals(NOW + 3600L, claims?.expirySeconds)
        assertEquals(listOf(AUDIENCE), claims?.audience)
        assertEquals("https://accounts.google.com", claims?.issuer)
        assertEquals(NONCE, claims?.nonce)
        assertEquals("owner@example.com", claims?.email)
    }

    @Test
    fun theSignatureSegmentIsNeverRead() {
        // The contract's own rule, pinned: two tokens identical in header and claims but with different
        // signature segments are judged identically, because nothing here looks at the third segment.
        val signed = jwtOf(claims = baseClaims(), nonce = NONCE, signature = "AAA")
        val differentlySigned = jwtOf(claims = baseClaims(), nonce = NONCE, signature = "ZZZ")

        assertEquals(judgeGoogleToken(signed, NONCE, AUDIENCE, NOW),
            judgeGoogleToken(differentlySigned, NONCE, AUDIENCE, NOW))
    }

    // ================================================================
    // helpers: a JWT built inside the test
    // ================================================================

    private fun baseClaims(
        exp: Long = NOW + 3600L,
        aud: Any = AUDIENCE,
        iss: String = "https://accounts.google.com",
        email: String? = "owner@example.com",
    ): MutableMap<String, Any> = mutableMapOf<String, Any>("exp" to exp).apply {
        this["aud"] = aud
        this["iss"] = iss
        if (email != null) this["email"] = email
    }

    /**
     * A JWT from the three segments, with the middle one assembled here rather than pasted.
     *
     * [nonce] is added to the claim map only when it is not null, so "a token with no nonce" and "a token
     * with an empty nonce" are two different tokens a test can ask for. [signature] is a placeholder on
     * purpose: it is never read, and this helper must not look like it validated one.
     */
    private fun jwtOf(
        claims: Map<String, Any>,
        nonce: String?,
        signature: String = "test-signature-not-verified",
    ): String {
        val claimMap = LinkedHashMap(claims)
        if (nonce != null) claimMap["nonce"] = nonce
        val header = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}"
        val body = jsonOf(claimMap)
        return base64UrlEncode(header) + "." + base64UrlEncode(body) + "." + signature
    }

    /** Just enough JSON for the values these tests use: strings, numbers, and an array of strings. */
    private fun jsonOf(values: Map<String, Any>): String =
        values.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
            "\"$key\":" + when (value) {
                is String -> "\"$value\""
                is Number -> value.toString()
                is List<*> -> value.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
                else -> "\"$value\""
            }
        }

    private fun base64UrlEncode(text: String): String = Rfc4648Base64.encode(text.toByteArray(Charsets.UTF_8))
        .trimEnd('=')
        .replace('+', '-')
        .replace('/', '_')

    private companion object {
        const val NOW = 1_700_000_000L
        const val NONCE = "b1946ac92492d2347c6235b4d2611184d1d2b4b4e1e1a1c1d1e1f1011121314a"
        const val AUDIENCE = "1044281816491-khjm91vf23ppttc9rrqpe2dou52e06qi.apps.googleusercontent.com"

        /** SHA-256("3f2504e0-4f89-11d3-9a0c-0305e82c3301"), computed independently of the production line. */
        const val EXPECTED_NONCE =
            "d1bfaf4aff653cb27984b7d978e51a7d406d1572df95d205c254beb18dc134d3"
    }
}
