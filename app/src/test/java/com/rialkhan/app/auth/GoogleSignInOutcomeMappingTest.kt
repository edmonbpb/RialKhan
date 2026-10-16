package com.rialkhan.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sign-in mapping on its own, with no Android and no device.
 *
 * [mapSignInResult] is where the app builds [GoogleIdentityOutcome.SignedIn], and it is the last thing
 * the door runs: [GoogleSignInLauncher.withFirebaseSession] ends by calling it on the session Firebase
 * just accepted. A test written here therefore reads the rule a person is shown rather than a copy of
 * it, and an address counted by it has already been vouched for by Firebase *and* comes with the id
 * token Firebase needs. Every branch here is a case the previous build would have read as success — a
 * session that named no address, a token-less result — so they are pinned as "not signed in" rather than
 * as a shape a caller has to remember to check.
 *
 * Two of this mapping's five branches cannot fire on the door, and they are named here instead of
 * quietly counted as covered: backing out, and the provider's own text, are decided before any socket is
 * opened by [payloadFromCredential], and the token-with-no-bytes refusal is answered one line earlier by
 * the socket gate **with the very same sentence**. They stay pinned because they are this function's own
 * contract, and removing them would leave the mapping free to drift away from the two halves the app
 * really runs — the ones below that turn a Firebase-accepted session into "signed in" or a refusal.
 */
class GoogleSignInOutcomeMappingTest {

    private val googleMessage = "Sign-in failed: [DEFAULT_SIGN_IN] A network error"

    @Test
    fun anAddressAndAnIdTokenTogetherAreTheOnlySignedInCase() {
        val outcome = mapSignInResult(
            email = "owner@gmail.com",
            idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            isCancellation = false,
            errorMessage = null,
        )

        assertEquals(GoogleIdentityOutcome.SignedIn("owner@gmail.com"), outcome)
    }

    @Test
    fun aMissingAddressIsNeverReadAsSignedIn() {
        for (email in listOf(null, "", "   ")) {
            val outcome = mapSignInResult(
                email = email,
                idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
                isCancellation = false,
                errorMessage = null,
            )
            assertFalse("a blank email ($email) must not unlock the app", outcome is GoogleIdentityOutcome.SignedIn)
            assertTrue(outcome is GoogleIdentityOutcome.Failed)
        }
    }

    /** An address alone is not a session: without the id token Firebase cannot be reached at all. */
    @Test
    fun anAddressWithoutAnIdTokenIsNotSignedIn() {
        for (idToken in listOf(null, "", "  ")) {
            val outcome = mapSignInResult(
                email = "owner@gmail.com",
                idToken = idToken,
                isCancellation = false,
                errorMessage = null,
            )
            assertFalse("a token-less result ($idToken) must not unlock the app",
                outcome is GoogleIdentityOutcome.SignedIn)
            assertTrue(outcome is GoogleIdentityOutcome.Failed)
            assertTrue("the reason has to name the missing token",
                (outcome as GoogleIdentityOutcome.Failed).reasonFa.contains("توکن"))
        }
    }

    @Test
    fun backingOutOfThePickerIsAChoiceAndNotAFault() {
        val outcome = mapSignInResult(
            email = "owner@gmail.com",
            idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            isCancellation = true,
            errorMessage = null,
        )

        assertEquals(GoogleIdentityOutcome.Cancelled, outcome)
        assertFalse(outcome is GoogleIdentityOutcome.Failed)
    }

    /** A cancellation that also carries a message is still the person backing out, not an error. */
    @Test
    fun cancellationOutranksWhateverTheTaskAlsoReported() {
        val outcome = mapSignInResult(
            email = null,
            idToken = null,
            isCancellation = true,
            errorMessage = googleMessage,
        )

        assertEquals(GoogleIdentityOutcome.Cancelled, outcome)
    }

    /**
     * Google's own sentence is kept inside [GoogleIdentityOutcome.Failed] instead of being replaced by
     * one the app invented, and the screen's prefix still wraps it.
     */
    @Test
    fun aFailedTaskKeepsGooglesOwnMessage() {
        val outcome = mapSignInResult(
            email = "owner@gmail.com",
            idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            isCancellation = false,
            errorMessage = googleMessage,
        )

        assertTrue(outcome is GoogleIdentityOutcome.Failed)
        assertEquals(googleMessage, (outcome as GoogleIdentityOutcome.Failed).reasonFa)
        assertTrue("the Persian lead-in is added by messageFa, not by dropping the reason",
            outcome.messageFa.contains(googleMessage))
        assertFalse(outcome is GoogleIdentityOutcome.SignedIn)
    }

    /** An exception with no readable text is still a failure, never a signed-in state. */
    @Test
    fun aFailureWithNoMessageStillRefusesToSignIn() {
        val outcome = mapSignInResult(
            email = "owner@gmail.com",
            idToken = null,
            isCancellation = false,
            errorMessage = "   ",
        )

        assertFalse(outcome is GoogleIdentityOutcome.SignedIn)
        assertTrue(outcome is GoogleIdentityOutcome.Failed)
    }

    // ---- the configuration gate -------------------------------------------

    /**
     * The rule behind [GoogleSignInLauncher.isConfigured]. No web client id means no `requestIdToken`,
     * so the door cannot open and the screen must say so before the first tap rather than fail after it.
     */
    @Test
    fun aBlankWebClientIdLeavesTheDoorUnconfigured() {
        for (id in listOf(null, "", "   ", "\t")) {
            assertFalse("a blank client id ($id) cannot configure sign-in", isIdentityConfigured(id))
        }
        assertTrue(isIdentityConfigured("1044281816491-khjm.apps.googleusercontent.com"))
    }

    /** The unconfigured answer is the one that carries the existing Persian explanation. */
    @Test
    fun unconfiguredStillReachesTheExistingPersianWording() {
        val message = GoogleIdentityOutcome.NotConfigured.messageFa

        assertTrue(message.isNotBlank())
        assertTrue("the reason is written in Persian, not left in English", message.hasPersianLetters())
        assertTrue("it names the door that is shut", message.contains("گوگل"))
    }

    @Test
    fun aRefusalTheAppInventedIsStillPersian() {
        val outcome = mapSignInResult(
            email = null,
            idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            isCancellation = false,
            errorMessage = null,
        ) as GoogleIdentityOutcome.Failed

        assertTrue(outcome.reasonFa.hasPersianLetters())
    }

    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }

    private companion object {
        /** The Arabic block, which is where Persian letters live. */
        const val PERSIAN_BEGIN = 0x0600
        const val PERSIAN_END = 0x06FF
    }
}
