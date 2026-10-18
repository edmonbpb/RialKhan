package com.rialkhan.app.auth

import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.util.RecogniserRoute
import com.rialkhan.app.util.guestScopeNoteFa
import com.rialkhan.app.util.recogniserRouteFa
import com.rialkhan.app.ui.viewmodel.chatRowsToPersistFor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-43 and B-39 - the two sentences the sign-in path is allowed to say.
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
 * Everything here is a JVM reading of a pure function: [userVisibleSignInFailureFa] and the promise
 * builder that outlived the door, now `com.rialkhan.app.util.guestScopeNoteFa` in
 * `util/SpeechHelper.kt` (the sign-in screen it was written for was deleted on 2026-10-17, see
 * `docs/reports/raw/no-login-gate-contract-2026-10-17.md`). No composable, no Robolectric, no device.
 * Persian that has to be matched exactly is either rebuilt from codepoints or sliced off that source
 * file, so this file stays pure ASCII and no guard can pass on a mangled shape of a sentence.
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
        // "khata-ye nashenakhte", an unknown error. It is what the sign-in control in Settings' Drive
        // card shows, since the full-screen door this label was written for was deleted (2026-10-17).
        // The break that reddens this is swallowing the empty case into a blank banner or into the page
        // label, which would claim a technical answer existed.
        for (empty in listOf(null, "", "   ", "\t\n")) {
            assertEquals(
                "an answer with no characters is not an answer that carried a technical page",
                DOOR_LABEL_FOR_NO_TEXT,
                userVisibleSignInFailureFa(empty),
            )
        }
        assertTrue("the sign-in path's label stopped being Persian", DOOR_LABEL_FOR_NO_TEXT.hasPersianLetters())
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
        // banner (T-19). The split is `chatRowsToPersistFor`'s rule; this pins that nothing the sign-in
        // path produces can walk back into it. Breaking it needs a change in the chat lane, never in
        // the files this item owns - which is what keeps the two items' reds disjoint.
        val rows = chatRowsToPersistFor(GeminiResult.Error(userVisibleSignInFailureFa(GOOGLE_403_PAGE)))

        assertTrue("a failure must write no chat row at all, got $rows", rows.isEmpty())
    }

    // ================================================================
    // B-39 - the sentence about the voice lane has to say where the voice goes.
    // ================================================================

    @Test
    fun theGuestDoorNamesGooglesOnlineRecogniserWhileNoOfflinePackageIsKnown() {
        // The state the app can actually see: it never installs and never checks an offline Persian
        // speech package, and the handset measured the system service answering with
        // "Failed to get language pack of required locale: error 12" and then going online. So the
        // sentence a person can read before the microphone opens must name the destination, not hint at
        // it. B-39 drove this off the deleted boolean overload; `false` was exactly the route where the
        // platform ruled out a local engine, so the claim is now pinned on that route directly.
        val note = guestScopeNoteFa(RecogniserRoute.OnlineEngineAnswered)

        assertTrue("the sentence stopped saying where the audio goes: $note", note.contains(ONLINE_DESTINATION_TAG))
        assertTrue("the locale the recogniser was asked in vanished: $note", note.contains(LOCALE_TAG))
        assertTrue("the sentence a person reads must stay Persian: $note", note.hasPersianLetters())
    }

    @Test
    fun theGuestDoorNoLongerPromisesThatNothingGoesToGoogle() {
        // "no data of any kind is sent to Google" - the words that were measured false, rebuilt here as
        // codepoints so the guard cannot pass by matching a mangled copy of the shape.
        //
        // Repointed when `RecogniserRoute.OfflineModelPresent` was deleted from the type: the offline
        // branch it used to walk is gone, so the case now walks every route that is left rather than
        // naming two of them, which is a stronger pin - a fourth state added later is covered without
        // anybody editing this list.
        for (route in RecogniserRoute.entries) {
            val note = guestScopeNoteFa(route)
            assertFalse(
                "the blanket promise is back, on the branch where route=$route",
                note.contains(NO_DATA_TO_GOOGLE_CLAIM),
            )
        }
    }

    // Deleted with the state it judged: `theOfflineBranchChangesTheSentenceAndDoesNotWhisperIt` pinned
    // the branch claiming the microphone works from an offline package on the device. That state had no
    // producer in production — the only public answer about a locale's offline model arrives on a
    // callback a pre-microphone disclosure cannot wait for — so keeping a guard on its sentence was
    // keeping the app able to say it. The rule around it survives and is still pinned: every state that
    // is left has its own sentence (`everyRouteStateHasItsOwnSentenceAndOnlyTheMeasuredOneNamesAnEngine`
    // in `MicRouteDisclosureHonestyTest` holds that pair apart, and
    // `theGuestDoorNamesGooglesOnlineRecogniserWhileNoOfflinePackageIsKnown` above still names the
    // destination on the one measured route).

    /**
     * The one case whose premise this change moved. It used to quote the sign-in screen's lead clause,
     * the one that opened by naming a guest mode (`GUEST_MODE_CLAIM` below holds those bytes), and that
     * lead was rewritten when the door was deleted: `util/SpeechHelper.kt`'s `GUEST_SCOPE_LEAD_FA` now
     * says that no part of the app is closed for want of a Google account, while
     * `GUEST_DRIVE_NEEDS_SESSION_FA` was left byte-for-byte alone.
     *
     * Repointed, not softened. The two independent pins are kept and neither one reads the file it
     * guards: no route's sentence may promise a mode nobody can reach any more, and the one limit that
     * is still true — only the Drive upload needs a session, and the local backup button named by
     * [LOCAL_BACKUP_BUTTON] works without one — must still be said. The middle of the sentence is
     * checked against the very route table the microphone surfaces read, so the promise on paper and
     * the notice on the sheet cannot drift apart.
     */
    @Test
    fun theSentenceStillSaysNothingIsClosedAndNamesTheOneLimit() {
        val lead = clauseOf(SPEECH_LEAD_MARKER)
        val tail = clauseOf(SPEECH_TAIL_MARKER)
        val route = RecogniserRoute.OnlineEngineAnswered
        val note = guestScopeNoteFa(route)

        assertTrue("the lead clause went blank, so the shape check below would pass on nothing", lead.isNotBlank())
        assertTrue("the tail clause went blank, same risk", tail.isNotBlank())
        assertEquals(
            "the sentence is lead + route + tail; anything else and this promise and the sheet's notice " +
                "stop being one sentence",
            lead + recogniserRouteFa(route) + tail,
            note,
        )
        RecogniserRoute.entries.forEach { state ->
            assertFalse(
                "the app is promising a guest mode again, on the branch where route=$state, in a build " +
                    "where the door that used to set it is deleted: ${guestScopeNoteFa(state)}",
                guestScopeNoteFa(state).contains(GUEST_MODE_CLAIM),
            )
        }
        assertFalse(
            "the word for a guest survives anywhere in a sentence meant for a person with no account: " +
                lead,
            lead.contains(GUEST_WORD),
        )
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

    /**
     * `util/SpeechHelper.kt`, the home the promise builder moved to when the sign-in screen was
     * deleted. Same rule as `DriveSendBusyStateTest.mainViewModelSource`: a source check that cannot
     * find its file throws instead of passing by reading nothing.
     */
    private fun speechHelperSource(): File {
        val fromModule = File("src/main/java/com/rialkhan/app/util/SpeechHelper.kt")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/util/SpeechHelper.kt")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no SpeechHelper.kt under ${System.getProperty("user.dir")} - this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }

    /**
     * The value of one of that file's private clause constants, assembled the way Kotlin assembles it:
     * every double-quoted span from the marker to the end of its `+` chain, concatenated with nothing
     * between. The two clauses are `private` in `util/SpeechHelper.kt`, so a test cannot reach them by
     * name — and retyping them here would let a guard pass on a copy a test keeps agreeing with. The
     * markers are matched on their `const val` line and asserted unique, so a mention in a comment
     * cannot be what this reads.
     *
     * One assumption is worth naming: the two clauses carry no backslash escape today (measured — the
     * only quote-like characters in them are the `«` `»` pair, which are not Kotlin escapes). If an
     * escaped quote is ever added, this returns a wrong string and the shape check goes red; it fails
     * loudly rather than quietly.
     */
    private fun clauseOf(marker: String): String {
        val source = speechHelperSource().readText()
        assertEquals(
            "the clause this case quotes must exist exactly once: $marker",
            1,
            source.split(marker).size - 1,
        )
        var cursor = source.indexOf(marker) + marker.length
        val clauses = mutableListOf<String>()
        while (true) {
            val open = source.indexOf('"', cursor)
            val close = if (open >= 0) source.indexOf('"', open + 1) else -1
            assertTrue("no string literal assigned to $marker", open >= 0 && close > open)
            clauses += source.substring(open + 1, close)
            var next = close + 1
            while (next < source.length && source[next].isWhitespace()) next++
            if (next >= source.length || source[next] != '+') break
            cursor = next + 1
        }
        return clauses.joinToString("")
    }

    private companion object {
        /** The two clauses of the voice-lane sentence, matched on the line that declares them. */
        const val SPEECH_LEAD_MARKER = "const val GUEST_SCOPE_LEAD_FA"
        const val SPEECH_TAIL_MARKER = "const val GUEST_DRIVE_NEEDS_SESSION_FA"

        /** The words the sentence must say out loud while no offline engine is known to exist. */
        const val ONLINE_DESTINATION_TAG = "Google online speech recognition"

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

        /**
         * "guest mode closes no part at all" - the lead clause the deleted sign-in screen opened with,
         * as codepoints. It was a presence pin while the door existed; a guest mode is now a state
         * nobody can enter, so the same bytes are kept as the ABSENCE pin
         * [theSentenceStillSaysNothingIsClosedAndNamesTheOneLimit] checks every route against.
         */
        val GUEST_MODE_CLAIM = faText(
            0x062D, 0x0627, 0x0644, 0x062A, 0x0020, 0x0645, 0x0647, 0x0645,
            0x0627, 0x0646, 0x0020, 0x0647, 0x06CC, 0x0686, 0x0020, 0x0628,
            0x062E, 0x0634, 0x06CC, 0x0020, 0x0631, 0x0627, 0x0020, 0x0646,
            0x0645, 0x06CC, 0x200C, 0x0628, 0x0646, 0x062F, 0x062F,
        )

        /** The word "mehman" (guest) on its own, so a reworded lead cannot smuggle the mode back in. */
        val GUEST_WORD = faText(0x0645, 0x0647, 0x0645, 0x0627, 0x0646)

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
