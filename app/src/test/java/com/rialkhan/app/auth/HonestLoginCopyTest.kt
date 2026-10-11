package com.rialkhan.app.auth

import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.ui.screens.guestScopeNoteFa
import com.rialkhan.app.ui.viewmodel.chatRowsToPersistFor
import com.rialkhan.app.util.RecogniserRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-43 and B-39 - the two sentences the login gate is allowed to say.
 *
 * Both defects were measured, not guessed:
 *  - a sign-in failure put **1826 characters** of Google's own 403 HTML page into the Persian banner
 *    (`docs/reports/raw/login-01-firebase-403-and-tunnel.txt`, the node in `login-01-error.xml`),
 *    because the exception's text was handed to the banner without being chosen;
 *  - the guest door promised "no data is sent to Google" while the voice sheet opened the microphone on
 *    Google's **online** recogniser (`docs/reports/raw/qa-48-device-second-pass.txt`:
 *    `NetworkSpeechRecognizer: Online recognizer - start listening`, beside
 *    `Failed to get language pack of required locale: error 12`).
 *
 * Everything here is a JVM reading of a pure function: [userVisibleSignInFailureFa] and the login
 * screen's promise builder. No composable, no Robolectric, no device. Persian that has to be matched
 * exactly is written as codepoints, so this file stays pure ASCII and no guard can pass on a mangled
 * shape of a sentence.
 */
class HonestLoginCopyTest {

    // ================================================================
    // B-43 - Google's page is not a reason.
    // ================================================================

    @Test
    fun theFixtureIsAsHeavyAsThePageThatWasMeasured() {
        // Without this, every "it is short now" guard below could be satisfied by a toy input. The
        // register's number is 1826 characters, and the measured text was Firebase's wrapper around
        // Google's page, which is what an exception message actually carries.
        assertTrue(
            "the fixture is ${GOOGLE_403_PAGE.length} characters; the measured failure carried 1826",
            GOOGLE_403_PAGE.length > 1826,
        )
    }

    @Test
    fun aGoogleHtmlPageIsNeverUsedAsTheSignInReason() {
        val shown = userVisibleSignInFailureFa(GOOGLE_403_PAGE)

        assertTrue("the banner would be showing markup again: $shown", shown.carriesNoMarkup())
        assertTrue(
            "the measured failure was 1826 characters; what is shown is ${shown.length} and the cap is " +
                "$SIGN_IN_FAILURE_MAX_CHARS",
            shown.length <= SIGN_IN_FAILURE_MAX_CHARS,
        )
        assertFalse(
            "the answer was poured through untouched, which is the defect this row was filed for",
            shown == GOOGLE_403_PAGE,
        )
        assertTrue("an empty banner tells the person nothing went wrong", shown.isNotBlank())
    }

    @Test
    fun thePageBoilerplateIsCutAndNotOnlyItsTags() {
        // Deleting `<style>` tags while keeping their contents would still paste a wall of CSS into the
        // banner, so the bodies have to go too.
        val shown = userVisibleSignInFailureFa(GOOGLE_403_PAGE)

        for (boilerplate in listOf("font-family", "margin", "DOCTYPE", "text-decoration", "display")) {
            assertFalse("`$boilerplate` is still on screen: $shown", shown.contains(boilerplate))
        }
    }

    @Test
    fun theStatusCodeAndTheRefusedPathSurviveTheStrip() {
        // A truncated-but-named reason beats a clean lie: support needs the code and the URL Google
        // refused, and both were inside the page that is now thrown away.
        val shown = userVisibleSignInFailureFa(GOOGLE_403_PAGE)

        assertTrue("the HTTP status vanished, so the reason cannot be looked up: $shown", shown.contains("403"))
        assertTrue("the refused request path vanished with it: $shown", shown.contains(REFUSED_PATH))
        assertTrue("the answer carried a request id and it was dropped: $shown", shown.contains(REQUEST_ID_VALUE))
    }

    @Test
    fun aPlainTechnicalReasonIsStillShownInItsOwnWords() {
        // Nothing here may invent a reason either: when the transport answered with a sentence and no
        // markup, that sentence is what the person reads, collapsed and capped.
        assertEquals(
            "a reason Google itself wrote must not be replaced by one the app invented",
            "Sign-in failed: [DEFAULT_SIGN_IN] a network error",
            userVisibleSignInFailureFa("Sign-in failed: [DEFAULT_SIGN_IN]   a network   error"),
        )
    }

    @Test
    fun aLongPlainAnswerIsCappedWithoutLosingItsCode() {
        val shown = userVisibleSignInFailureFa("HTTP 503 upstream busy. " + "detail ".repeat(80))

        assertTrue("${shown.length} characters is more than a banner may hold", shown.length <= SIGN_IN_FAILURE_MAX_CHARS)
        assertTrue("the cap cut the status code away: $shown", shown.contains("503"))
    }

    @Test
    fun anAnswerThatCarriedNoTextKeepsTheDoorsOwnLabel() {
        // The label below is that wording, rebuilt from codepoints; transliterated it is
        // "khata-ye nashenakhte", an unknown error.
        // The break that reddens this is swallowing the empty case into a blank banner or into the page
        // label, which would claim a technical answer existed.
        for (empty in listOf(null, "", "   ", "\t\n")) {
            assertEquals(
                "an answer with no characters is not an answer that carried a technical page",
                DOOR_LABEL_FOR_NO_TEXT,
                userVisibleSignInFailureFa(empty),
            )
        }
        assertTrue("the door's label stopped being Persian", DOOR_LABEL_FOR_NO_TEXT.hasPersianLetters())
    }

    @Test
    fun theDoorRoutesEverySuppliedReasonThroughTheStrip() {
        // The seam the real failure goes through: `suppliedReason()` feeds both the picker's refusal and
        // the Firebase refusal, so if it stopped filtering, the page would be back on the screen.
        val fromFirebase = IllegalStateException(GOOGLE_403_PAGE).suppliedReason()
        val fromPicker = RuntimeException(GOOGLE_403_PAGE).suppliedReason()

        assertTrue("the page came back through suppliedReason(): $fromFirebase", fromFirebase.carriesNoMarkup())
        assertTrue("the page came back through suppliedReason(): $fromPicker", fromPicker.carriesNoMarkup())
        assertEquals("the same answer must not read two different ways", fromFirebase, fromPicker)
    }

    @Test
    fun theComposedSignInBannerCarriesNoMarkupAndOneShortReason() {
        // What the person reads is `messageFa` over the outcome, so the composition has to stay clean -
        // not only the function in isolation.
        val outcome = mapSignInResult(
            email = "owner@gmail.com",
            idToken = "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            isCancellation = false,
            errorMessage = IllegalStateException(GOOGLE_403_PAGE).suppliedReason(),
        )

        assertTrue("a refusal must read as a refusal, not a session", outcome is GoogleIdentityOutcome.Failed)
        val banner = outcome.messageFa
        assertTrue("markup reached the composed banner: $banner", banner.carriesNoMarkup())
        assertTrue("the composed banner is ${banner.length} characters", banner.length <= 400)
    }

    @Test
    fun aSignInFailureNeverBecomesAnAssistantRow() {
        // B-43's older shape: this same text used to land in the assistant history, not only in the
        // banner (T-19). The split is `chatRowsToPersistFor`'s rule; this pins that nothing the login
        // gate produces can walk back into it. Breaking it needs a change in the chat lane, never in
        // the files this item owns - which is what keeps the two items' reds disjoint.
        val rows = chatRowsToPersistFor(GeminiResult.Error(userVisibleSignInFailureFa(GOOGLE_403_PAGE)))

        assertTrue("a failure must write no chat row at all, got $rows", rows.isEmpty())
    }

    // ================================================================
    // B-39 - the guest door has to say where the voice goes.
    // ================================================================

    @Test
    fun theGuestDoorNamesGooglesOnlineRecogniserWhileNoOfflinePackageIsKnown() {
        // The state the app can actually see: it never installs and never checks an offline Persian
        // speech package, and the handset measured the system service answering with
        // "Failed to get language pack of required locale: error 12" and then going online. So the door
        // the person reads before the microphone may open must name the destination, not hint at it.
        // B-39 drove this off the deleted boolean overload; `false` was exactly the route where the
        // platform ruled out a local engine, so the claim is now pinned on that route directly.
        val note = guestScopeNoteFa(RecogniserRoute.OnlineEngineAnswered)

        assertTrue("the door stopped saying where the audio goes: $note", note.contains(ONLINE_DESTINATION_TAG))
        assertTrue("the locale the recogniser was asked in vanished: $note", note.contains(LOCALE_TAG))
        assertTrue("the sentence a person reads must stay Persian: $note", note.hasPersianLetters())
    }

    @Test
    fun theGuestDoorNoLongerPromisesThatNothingGoesToGoogle() {
        // "no data of any kind is sent to Google" - the words that were measured false, rebuilt here as
        // codepoints so the guard cannot pass by matching a mangled copy of the shape.
        for (route in listOf(RecogniserRoute.OnlineEngineAnswered, RecogniserRoute.OfflineModelPresent)) {
            val note = guestScopeNoteFa(route)
            assertFalse(
                "the blanket promise is back, on the branch where route=$route",
                note.contains(NO_DATA_TO_GOOGLE_CLAIM),
            )
        }
    }

    @Test
    fun theOfflineBranchChangesTheSentenceAndDoesNotWhisperIt() {
        // Both branches say something about the voice lane; neither is the old blanket claim, and the
        // offline one may not repeat the online destination it is denying.
        val online = guestScopeNoteFa(RecogniserRoute.OnlineEngineAnswered)
        val offline = guestScopeNoteFa(RecogniserRoute.OfflineModelPresent)

        assertNotEquals("the promise is one fixed sentence, so it cannot depend on the state", online, offline)
        assertFalse("the offline branch still sends the audio to Google's online engine: $offline", offline.contains(ONLINE_DESTINATION_TAG))
        assertTrue("the offline branch says nothing about the voice lane: $offline", offline.contains(OFFLINE_ENGINE_TAG))
        assertTrue("the offline branch forgot the locale it speaks: $offline", offline.contains(LOCALE_TAG))
    }

    @Test
    fun theDoorStillSaysGuestModeClosesNothingAndNamesTheOneLimit() {
        // The true halves of the old promise survived the correction: everything opens, and only Drive
        // backup needs a Google session. Losing either would trade one dishonest line for another.
        val note = guestScopeNoteFa(RecogniserRoute.OnlineEngineAnswered)

        assertTrue("the door no longer says guest mode opens everything: $note", note.contains(GUEST_OPENS_EVERYTHING))
        assertTrue("the local backup route is gone from the promise: $note", note.contains(LOCAL_BACKUP_BUTTON))
    }

    // ================================================================
    // helpers
    // ================================================================

    /** Persian letters live in the Arabic block; a mangled copy of the shape would not be in it. */
    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }

    /** Neither a live tag, nor an entity-encoded one, may be what a person is shown. */
    private fun String.carriesNoMarkup(): Boolean =
        !contains('<') && !contains('>') && !contains("&lt;") && !contains("&gt;")

    private companion object {
        /** The words the door must say out loud while no offline engine is known to exist. */
        const val ONLINE_DESTINATION_TAG = "Google online speech recognition"

        /** What the other branch says instead, so the two cannot silently become one sentence. */
        const val OFFLINE_ENGINE_TAG = "offline speech package"

        /** The locale the recogniser was asked in, from `SpeechHelper.PersianTag`. */
        const val LOCALE_TAG = "fa-IR"

        /** "no data of any kind is sent to Google." - the measured-false promise, as codepoints. */
        val NO_DATA_TO_GOOGLE_CLAIM = faText(
            0x0647, 0x06CC, 0x0686, 0x0020, 0x062F, 0x0627, 0x062F, 0x0647,
            0x200C, 0x0627, 0x06CC, 0x0020, 0x0628, 0x0647, 0x0020, 0x06AF,
            0x0648, 0x06AF, 0x0644, 0x0020, 0x0641, 0x0631, 0x0633, 0x062A,
            0x0627, 0x062F, 0x0647, 0x0020, 0x0646, 0x0645, 0x06CC, 0x200C,
            0x0634, 0x0648, 0x062F, 0x002E,
        )

        /** "guest mode closes no part at all" - the true half of the old promise, as codepoints. */
        val GUEST_OPENS_EVERYTHING = faText(
            0x062D, 0x0627, 0x0644, 0x062A, 0x0020, 0x0645, 0x0647, 0x0645,
            0x0627, 0x0646, 0x0020, 0x0647, 0x06CC, 0x0686, 0x0020, 0x0628,
            0x062E, 0x0634, 0x06CC, 0x0020, 0x0631, 0x0627, 0x0020, 0x0646,
            0x0645, 0x06CC, 0x200C, 0x0628, 0x0646, 0x062F, 0x062F,
        )

        /** The name of the one button that buys a local backup, quoted inside the promise. */
        val LOCAL_BACKUP_BUTTON = faText(
            0x0633, 0x0627, 0x062E, 0x062A, 0x0020, 0x0641, 0x0627, 0x06CC,
            0x0644, 0x0020, 0x067E, 0x0634, 0x062A, 0x06CC, 0x0628, 0x0627,
            0x0646,
        )

        /** The URL Google refused, straight out of the measured page. */
        const val REFUSED_PATH = "/identitytoolkit/v3/relyingparty/verifyAssertion"

        const val REQUEST_ID_VALUE = "req_A1b2C3d4E5f6G7h8"

        /**
         * The label this door used for an error that carried no text, as codepoints (khata-ye
         * nashenakhte, "an unknown error", U+062E U+0637 U+0627 U+06CC ... ). Written as numbers so one
         * dropped letter cannot pass the guard.
         */
        val DOOR_LABEL_FOR_NO_TEXT = faText(
            0x062E, 0x0637, 0x0627, 0x06CC, 0x0020,
            0x0646, 0x0627, 0x0634, 0x0646, 0x0627, 0x062E, 0x062A, 0x0647,
        )

        const val PERSIAN_BEGIN = 0x0600
        const val PERSIAN_END = 0x06FF

        /**
         * The measured 403 page as Firebase Auth wrapped it into its exception message: markup, a
         * `<style>` body, entity-encoded brackets, and the one human sentence the page carries.
         */
        val GOOGLE_403_PAGE = buildString {
            append("An internal error has occurred. [ Json conversion failed! Failed to parse error ")
            append("for string [<!DOCTYPE html><html lang=en><head>")
            append("<meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\">")
            append("<title>Error 403 (Forbidden)!!1</title>")
            append("<style>body,div,html{margin:0;padding:0;font-family:arial,sans-serif}")
            append("a{color:#12c;text-decoration:none}#gc-feedback{width:80%}")
            repeat(60) { index -> append(".f").append(index).append("{display:none}") }
            append("</style></head><body>")
            append("<div><img src=\"//www.google.com/images/errortypes.png\" alt=\"\">")
            append("<p><b>Your client does not have permission to get URL <code>")
            append(REFUSED_PATH)
            append("</code> from this server. ")
            append("(IP: 21.118.99.4, request-id: ").append(REQUEST_ID_VALUE).append(", ")
            append("&lt;not a tag&gt;&nbsp;&quot;quoted&quot;) ")
            repeat(30) { index -> append("filler-token-").append(index).append(' ') }
            append("</b></p></div></body></html> ] ]")
        }
    }
}

/**
 * Persian rebuilt from codepoints, so this file stays pure ASCII and a guard cannot pass on a mangled
 * shape of a sentence. Top-level because the constants above live in the companion object.
 */
private fun faText(vararg codepoints: Int): String = String(codepoints.map { it.toChar() }.toCharArray())
