package com.rialkhan.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three states a Credential Manager payload can arrive in, named here once so every test below reads
 * the same words. [payloadFromCredential] is the whole decision the picker makes before a socket is
 * opened, and these are its only three inputs: what the payload carried, whether the person backed out,
 * and what the provider said when it did not.
 */
private const val WELL_FORMED_ID_TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiJya2FsIn0.sig"

/** A payload whose id-token field is absent — what `GoogleIdTokenCredential.createFrom` throws for. */
private const val NO_TOKEN_LABEL = "no token field"

/** A payload whose id-token field is there and empty, which the picker must not read as a token. */
private val BLANK_STRINGS: List<String?> = listOf("", "   ", "\t")

/** The provider's own sentence, the kind `GetCredentialUnknownException` carries. */
private const val PROVIDER_MESSAGE = "When attempting to convert get response, null credential found"

/** Cancellation text the real exception always ships with — it must never outrank the choice itself. */
private const val CANCELLATION_MESSAGE = "The request from the user has been cancelled"

/**
 * The picker's payload decision, on its own, with no Android and no device.
 *
 * [CredentialPayload.Exchangeable] is the only state allowed to reach Firebase, so every case that is not
 * a well-formed token is pinned as a [CredentialPayload.Ended] carrying a refusal — including the two
 * shapes a person actually produces: backing out of the page, and a payload with no id token in it.
 *
 * No branch here may name an address, and that is the part this delivery measured rather than assumed:
 * `googleid:1.1.1` gives `GoogleIdTokenCredential` no e-mail getter at all, so the address belongs to the
 * Firebase answer and [payloadFromCredential] has nothing to say about it. The rule that a token with no
 * bytes in it counts as absent is [idTokenExchange]'s, shared with [mapSignInResult]; these cases pin the
 * picker's half of that sharing, so changing one boundary cannot quietly move the other.
 */
class CredentialPayloadOutcomeTest {

    private companion object {
        /** The Arabic block, which is where Persian letters live. */
        const val PERSIAN_BEGIN = 0x0600

        const val PERSIAN_END = 0x06FF

        /** The word a refusal this app writes has to keep: the person was given an address, so say what is missing. */
        const val TOKEN_WORD = "توکن"
    }

    // ---- the three payload states -------------------------------------------

    /** A payload with no id-token field is a refusal, and the socket to Firebase is never reached. */
    @Test
    fun aPayloadWithNoIdTokenFieldEndsTheAttempt() {
        val payload = payloadFromCredential(
            idToken = null,
            isCancellation = false,
            errorMessage = null,
        )

        assertTrue("$NO_TOKEN_LABEL must end the attempt", payload is CredentialPayload.Ended)
        assertFalse("a token-less payload can never be exchanged",
            payload is CredentialPayload.Exchangeable)
        val failure = (payload as CredentialPayload.Ended).outcome as GoogleIdentityOutcome.Failed
        assertTrue("$NO_TOKEN_LABEL must still name the missing token in its reason",
            failure.reasonFa.contains(TOKEN_WORD))
    }

    /** An empty id-token field is the same refusal: blank means absent, and nothing else is judged. */
    @Test
    fun aPayloadWhoseIdTokenHasNoBytesIsNotExchangeable() {
        for (idToken in BLANK_STRINGS) {
            val payload = payloadFromCredential(
                idToken = idToken,
                isCancellation = false,
                errorMessage = null,
            )

            assertTrue("a blank token ('$idToken') must end the attempt",
                payload is CredentialPayload.Ended)
            val failure = (payload as CredentialPayload.Ended).outcome as GoogleIdentityOutcome.Failed
            assertTrue("the reason has to name the missing token, not invent another",
                failure.reasonFa.contains(TOKEN_WORD))
        }
    }

    /** The one state that buys a session, and the token crosses over byte for byte. */
    @Test
    fun aWellFormedPayloadIsTheOnlyExchangeableState() {
        val payload = payloadFromCredential(
            idToken = WELL_FORMED_ID_TOKEN,
            isCancellation = false,
            errorMessage = null,
        )

        assertEquals(CredentialPayload.Exchangeable(WELL_FORMED_ID_TOKEN), payload)
        assertFalse(payload is CredentialPayload.Ended)
        val exchangeable = payload as CredentialPayload.Exchangeable
        assertEquals("the token must be handed on unchanged", WELL_FORMED_ID_TOKEN, exchangeable.idToken)
    }

    // ---- what outranks a payload -------------------------------------------

    /**
     * The order the delivery depends on: Credential Manager reports a dismissed page as a cancellation
     * that *also* carries text, so reading the message first would turn the person's own choice into a
     * fault they did not cause.
     */
    @Test
    fun backingOutOfThePageOutranksTheTextThatComesWithIt() {
        val payload = payloadFromCredential(
            idToken = WELL_FORMED_ID_TOKEN,
            isCancellation = true,
            errorMessage = CANCELLATION_MESSAGE,
        )

        assertEquals(CredentialPayload.Ended(GoogleIdentityOutcome.Cancelled), payload)
        assertFalse("a token the person walked away from is never exchanged",
            payload is CredentialPayload.Exchangeable)
        val outcome = (payload as CredentialPayload.Ended).outcome
        assertTrue("a choice is not a failure", outcome is GoogleIdentityOutcome.Cancelled)
    }

    /** A cancellation with nothing else in it is the same answer, whatever the token field held. */
    @Test
    fun aCancellationIsACancellationWhicheverPayloadCameWithIt() {
        for (idToken in listOf(null, "", WELL_FORMED_ID_TOKEN)) {
            val payload = payloadFromCredential(
                idToken = idToken,
                isCancellation = true,
                errorMessage = null,
            )

            val outcome = (payload as CredentialPayload.Ended).outcome
            assertEquals(GoogleIdentityOutcome.Cancelled, outcome)
        }
    }

    /**
     * The provider's own sentence is kept inside the refusal instead of being replaced by one this app
     * invented, and the screen's prefix still wraps it.
     */
    @Test
    fun aRefusalFromTheProviderKeepsItsOwnWords() {
        val payload = payloadFromCredential(
            idToken = WELL_FORMED_ID_TOKEN,
            isCancellation = false,
            errorMessage = PROVIDER_MESSAGE,
        )

        assertFalse("a provider error is never an exchange", payload is CredentialPayload.Exchangeable)
        val failure = (payload as CredentialPayload.Ended).outcome as GoogleIdentityOutcome.Failed
        assertEquals(PROVIDER_MESSAGE, failure.reasonFa)
        assertTrue("the Persian lead-in comes from messageFa, not by dropping the reason",
            failure.messageFa.contains(PROVIDER_MESSAGE))
    }

    /** An exception that carried no readable text is not a fault worth reporting over a real token. */
    @Test
    fun aBlankProviderMessageDoesNotSwallowAGoodToken() {
        for (errorMessage in BLANK_STRINGS) {
            val payload = payloadFromCredential(
                idToken = WELL_FORMED_ID_TOKEN,
                isCancellation = false,
                errorMessage = errorMessage,
            )

            assertTrue("an empty message ('$errorMessage') must not hide a usable token",
                payload is CredentialPayload.Exchangeable)
        }
    }

    // ---- the shape of the answer -------------------------------------------

    /**
     * No combination of these three inputs may read as a signed-in state: an address is Firebase's to
     * name, and this decision runs before Firebase is asked anything. The sweep is exhaustive over the
     * inputs the picker can produce — four token states, four messages, two cancellation flags — so the
     * count it asserts is a measured number and not a claim about coverage.
     */
    @Test
    fun noPayloadDecisionAloneEverClaimsASession() {
        val tokens = listOf(null, "", "   ", WELL_FORMED_ID_TOKEN)
        val messages = listOf(null, "", "  ", PROVIDER_MESSAGE)
        var decided = 0

        for (token in tokens) {
            for (message in messages) {
                for (cancellation in listOf(false, true)) {
                    val payload = payloadFromCredential(
                        idToken = token,
                        isCancellation = cancellation,
                        errorMessage = message,
                    )
                    decided += 1
                    val outcome: GoogleIdentityOutcome? = when (payload) {
                        is CredentialPayload.Ended -> payload.outcome
                        is CredentialPayload.Exchangeable -> null
                    }
                    assertFalse(
                        "a payload decision must never claim an address " +
                            "($token/$message/$cancellation)",
                        outcome is GoogleIdentityOutcome.SignedIn,
                    )
                }
            }
        }

        assertEquals("the sweep must actually have run every combination", tokens.size * messages.size * 2, decided)
        assertEquals(32, decided)
    }

    /** Every reason this decision writes itself is Persian; the provider's own text is the only exception. */
    @Test
    fun anInventedRefusalIsStillPersian() {
        for (token in listOf<String?>(null) + BLANK_STRINGS) {
            val ended = payloadFromCredential(
                idToken = token,
                isCancellation = false,
                errorMessage = null,
            ) as CredentialPayload.Ended

            val failure = ended.outcome as GoogleIdentityOutcome.Failed
            assertTrue(failure.reasonFa.hasPersianLetters())
        }
    }

    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }
}
