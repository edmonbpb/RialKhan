package com.rialkhan.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-42 - a fault is only half a banner; the blocked-transport case has to say what to do.
 *
 * Register row B-42, re-measured on the owner's handset (`docs/reports/raw/login-01-firebase-403-and-tunnel.txt`):
 * with the handset on `NOT_VPN`, Google answered `verifyAssertion` with its 403 page, Firebase wrapped
 * that page in its own exception text, and the banner ended at the sentence saying the session was not
 * built. It named the failure and nothing else, so the person had no next move. With the tunnel up the
 * same sign-in completed.
 *
 * The register's fix cell asks for one actionable Persian sentence, and the owner wrote it. Two rules
 * guard it here, and both must be able to redden:
 *  - a transport page carries that sentence, exactly as written, once;
 *  - every other Firebase failure does not, because advice invented for an ordinary fault would trade
 *    one dishonest line for another.
 *
 * Everything here is a JVM reading of pure functions: [firebaseFailedFa], [isTransportPageAnswer] and
 * [userVisibleSignInFailureFa]. No Android, no device. Persian that must match exactly is written as
 * codepoints, so this file stays pure ASCII and no guard can pass on a mangled shape of the sentence.
 */
class TunnelAdviceOnBlockedTransportTest {

    // ================================================================
    // the blocked page: the advice belongs here
    // ================================================================

    @Test
    fun aTransportPageTellsThePersonToTurnOnTheTunnel() {
        val banner = firebaseFailedFa(IllegalStateException(FIREBASE_403_WRAPPER))

        assertTrue(
            "a blocked page names the failure and not what to do about it: $banner",
            banner.contains(TUNNEL_ADVICE),
        )
        assertEquals(
            "the owner's sentence must appear once, whole, and not be decorated: $banner",
            1,
            banner.split(TUNNEL_ADVICE).size - 1,
        )
    }

    @Test
    fun theAdviceSitsBesideTheReasonTheBannerAlreadyShows() {
        // The repair is added to the banner, not swapped for it: B-43's reason and B-42's advice are
        // both the person's, and the app still has to name the status code a support answer starts from.
        val reason = userVisibleSignInFailureFa(FIREBASE_403_WRAPPER)
        val banner = firebaseFailedFa(IllegalStateException(FIREBASE_403_WRAPPER))

        assertTrue("the reason stopped being shown: $banner", banner.contains(reason))
        assertTrue(
            "the advice must follow the reason, not lead it: $banner",
            banner.indexOf(TUNNEL_ADVICE) > banner.indexOf(reason),
        )
        assertTrue("the banner must stay the Persian sentence it was: $banner", banner.hasPersianLetters())
    }

    // ================================================================
    // every other Firebase failure: the advice does not belong here
    // ================================================================

    @Test
    fun anOrdinaryFirebaseFailureDoesNotTellThePersonToTurnOnTheTunnel() {
        // Removing the gate, or testing the page on the *stripped* text instead of the answer, turns
        // this red: a fault the SDK reported in its own words is not a blocked path.
        for (answer in ORDINARY_ANSWERS) {
            val banner = firebaseFailedFa(IllegalStateException(answer))

            assertFalse(
                "the tunnel was named for an answer that was no page ($answer): $banner",
                banner.contains(TUNNEL_ADVICE),
            )
        }
    }

    @Test
    fun aFailureThatCarriedNoAnswerAtAllIsNotABlockedPathEither() {
        // A message-less throwable is the shape a timeout wrapper or a bare SDK fault arrives in. It
        // proves nothing about the network, so the repair may not be claimed for it.
        val banner = firebaseFailedFa(IllegalStateException())

        assertFalse("silence is not a blocked path: $banner", banner.contains(TUNNEL_ADVICE))
    }

    @Test
    fun theAdviceAndThePageDecisionNeverDisagree() {
        // One table, both directions. The advice may not be gated on a second `contains('<')` written
        // beside the banner rule: the two copies are allowed to agree today, and nothing here would notice
        // when they stopped. Breaking that takes the shared [isTransportPageAnswer] away from one caller.
        for (answer in PAGES_AND_PLAIN_ANSWERS) {
            val banner = firebaseFailedFa(IllegalStateException(answer))

            assertEquals(
                "the advice and the page test disagree about: $answer",
                isTransportPageAnswer(answer),
                banner.contains(TUNNEL_ADVICE),
            )
        }
    }

    // ================================================================
    // helpers
    // ================================================================

    /** Persian letters live in the Arabic block; a mangled copy of the shape would not be in it. */
    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }

    private companion object {

        /**
         * The advice sentence, as codepoints. It used to say "turn the tunnel on"; that was false on
         * 2026-10-23 for a phone whose tunnel was already up and whose exit Google still refused, so it
         * now names the exit as the thing to change first. Written here by hand from the contract rather
         * than copied out of the production file, so file and test have to agree independently.
         */
        val TUNNEL_ADVICE = faText(
            0x627, 0x62a, 0x635, 0x627, 0x644, 0x20, 0x628, 0x647, 0x20, 0x6af, 0x648, 0x6af,
            0x644, 0x20, 0x628, 0x631, 0x642, 0x631, 0x627, 0x631, 0x20, 0x646, 0x634, 0x62f,
            0x2e, 0x20, 0x627, 0x6af, 0x631, 0x20, 0x641, 0x6cc, 0x644, 0x62a, 0x631, 0x634,
            0x6a9, 0x646, 0x20, 0x631, 0x648, 0x634, 0x646, 0x20, 0x627, 0x633, 0x62a, 0x60c,
            0x20, 0x62e, 0x631, 0x648, 0x62c, 0x6cc, 0x650, 0x20, 0x622, 0x646, 0x20, 0x631,
            0x627, 0x20, 0x639, 0x648, 0x636, 0x20, 0x6a9, 0x646, 0x61b, 0x20, 0x648, 0x6af,
            0x631, 0x646, 0x647, 0x20, 0x631, 0x648, 0x634, 0x646, 0x634, 0x20, 0x6a9, 0x646,
            0x20, 0x648, 0x20, 0x62f, 0x648, 0x628, 0x627, 0x631, 0x647, 0x20, 0x62a, 0x644,
            0x627, 0x634, 0x20, 0x6a9, 0x646, 0x2e,
        )

        /** The path Google refused, straight out of the measured page. */
        const val REFUSED_PATH = "/identitytoolkit/v3/relyingparty/verifyAssertion"

        const val REQUEST_ID_VALUE = "req_A1b2C3d4E5f6G7h8"

        /** Firebase Auth wrapping Google's own page into its exception message, as measured. */
        val FIREBASE_403_WRAPPER = buildString {
            append("An internal error has occurred. [ Json conversion failed! Failed to parse error ")
            append("for string [<!DOCTYPE html><html lang=en><head>")
            append("<title>Error 403 (Forbidden)!!1</title></head><body>")
            append("<p>Your client does not have permission to get URL ")
            append(REFUSED_PATH)
            append(" from this server. (request-id: ")
            append(REQUEST_ID_VALUE)
            append(")</p></body></html> ] ]")
        }

        /** A page with no status code in it, so the banner has no Latin marker beside the advice. */
        const val BARE_PAGE = "<html><body>Service Unavailable</body></html>"

        /** Answers in their own words: Firebase faults that carry no markup and never were a page. */
        val ORDINARY_ANSWERS = listOf(
            "Sign-in failed: [DEFAULT_SIGN_IN] a network error",
            "An internal error has occurred. [ Json conversion failed! ]",
            "The credential is no longer valid. Please sign in again.",
            "DEVELOPER_MESSAGE: Play services provider is not initialized",
            "",
        )

        /** Both halves at once, so the table above crosses the boundary in each direction. */
        val PAGES_AND_PLAIN_ANSWERS = listOf(FIREBASE_403_WRAPPER, BARE_PAGE) + ORDINARY_ANSWERS

        const val PERSIAN_BEGIN = 0x0600
        const val PERSIAN_END = 0x06FF

        /**
         * Persian rebuilt from codepoints. Private to this file, so this file stays pure ASCII and a guard
         * cannot pass on a mangled shape of a sentence.
         */
        fun faText(vararg codepoints: Int): String =
            String(codepoints.map { it.toChar() }.toCharArray())
    }
}
