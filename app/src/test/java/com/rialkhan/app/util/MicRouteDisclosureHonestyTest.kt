package com.rialkhan.app.util

import com.rialkhan.app.ui.screens.guestScopeNoteFa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B-59 - the app must not tell a user a fact about the recogniser it never asked the platform for, and
 * the sentence about where the voice goes has to sit on a surface the person reaches before the
 * microphone opens.
 *
 * What was measured in this tree, not assumed: nothing in `app/src/main/java` queries a `speechservices`
 * or `voiceinteraction` role, an offline language pack, or which engine answered the last session. The
 * only recogniser pre-check is [SpeechHelper.transcriptFlow]'s `isRecognitionAvailable`, which the online
 * engine satisfies too, and [SpeechHelper.VoiceAvailability] is read from the text-to-speech engine's
 * `setLanguage` answer - that is *speaking*, a different service from the one handed the recognition
 * Intent. So the honest state is "not measured", and the wording that follows from it says the limit
 * rather than naming an engine.
 *
 * Plain JUnit over pure functions plus two source pins for the wiring a JVM cannot invoke. Persian that
 * has to match exactly is written as `\uXXXX` escapes so this file stays pure ASCII and no guard can
 * pass on a mangled shape of a sentence.
 */
class MicRouteDisclosureHonestyTest {

    private val routeSentence = recogniserRouteFa(RecogniserRoute.NotMeasured)

    // ---- the defect: a claim the app never measured --------------------------------------

    /**
     * B-59: the sentence for a route nobody asked about has to admit it is not known, and must name no
     * engine - replacing "no data goes to Google" with "Google's online engine has it" is the same defect
     * wearing the opposite sign.
     */
    @Test
    fun theUnmeasuredRouteSaysTheAppCannotTellAndNamesNoEngine() {
        assertTrue(
            "the door no longer admits the app never asks which recogniser answers: $routeSentence",
            routeSentence.contains(NOT_ASKED_CLAUSE),
        )
        assertTrue(
            "the sentence must say it cannot tell WHICH engine, in the words the offline branch uses: " +
                routeSentence,
            routeSentence.contains(WHICH_ENGINE_CLAUSE),
        )
        assertTrue(
            "the limit has to be stated as a possibility, not a denial: $routeSentence",
            routeSentence.contains(MAY_CLAUSE),
        )
        assertTrue(
            "the one thing the user must learn is that the audio can leave the phone: $routeSentence",
            routeSentence.contains(INTERNET_CLAUSE),
        )
        assertFalse(
            "an engine is named as established fact on the branch that says nothing was measured: " +
                routeSentence,
            routeSentence.contains(GOOGLE_ENGINE_TAG),
        )
        assertFalse(
            "the unmeasured branch claims an offline package exists: $routeSentence",
            routeSentence.contains(OFFLINE_PACKAGE_TAG),
        )
    }

    /**
     * Three states, three sentences. The two measured ones keep the wording the door shipped, so wiring
     * a real probe later changes which state is published, never what the words mean.
     */
    @Test
    fun everyRouteStateHasItsOwnSentenceAndOnlyMeasuredOnesNameAnEngine() {
        val offline = recogniserRouteFa(RecogniserRoute.OfflineModelPresent)
        val online = recogniserRouteFa(RecogniserRoute.OnlineEngineAnswered)

        assertNotEquals("an offline package and an online answer cannot be one sentence", offline, online)
        assertNotEquals("the unmeasured state collapsed into the offline wording", routeSentence, offline)
        assertNotEquals("the unmeasured state collapsed into the online wording", routeSentence, online)
        assertTrue("the offline state lost the thing it measured: $offline", offline.contains(OFFLINE_PACKAGE_TAG))
        assertTrue("the online state lost the engine it measured: $online", online.contains(GOOGLE_ENGINE_TAG))
        assertTrue("both measured states still name the locale the recogniser was asked in: $offline / $online",
            offline.contains(LOCALE_TAG) && online.contains(LOCALE_TAG))
    }

    /** The door and the microphone surface must not be able to tell two stories about one recording. */
    @Test
    fun theDoorAndTheMicSheetRenderTheSameRouteSentence() {
        val notice = micRouteNoticeFa()
        val door = guestScopeNoteFa(currentRecogniserRoute())

        assertTrue("the sheet's notice is blank, so the mic opens with no disclosure: $notice", notice.isNotBlank())
        assertEquals(
            "the mic surfaces stopped reading the route table: sheet says \"$notice\", the route says " +
                "\"" + recogniserRouteFa(currentRecogniserRoute()) + '"',
            recogniserRouteFa(currentRecogniserRoute()),
            notice,
        )
        assertTrue(
            "the sign-in door no longer carries the same sentence the sheet shows: $door",
            door.contains(notice),
        )
    }

    /** B-59: until something asks the platform, `NotMeasured` is the only state this app may publish. */
    @Test
    fun nothingIsClaimedAboutTheRouteUntilSomethingAsksThePlatform() {
        assertEquals(
            "a route state was published that no code measured - this is the exact claim B-59 was filed " +
                "about, and it may change only together with a real platform probe",
            RecogniserRoute.NotMeasured,
            currentRecogniserRoute(),
        )
    }

    // ---- the wiring a JVM cannot invoke ---------------------------------------------------

    /**
     * WIRING, read off the source: the voice sheet is the surface the register names, and it is mounted
     * (`SettingsScreen`), unlike the live-voice strip. The notice has to be rendered there, above the
     * controls, because a disclosure on a screen a guest never returns to is the half of B-59 the door
     * could never fix on its own.
     */
    @Test
    fun theVoiceSheetRendersTheRouteNoticeBeforeItsControls() {
        val sheet = bodyOf(SHEET, "fun VoiceCustomizationSheet(")

        assertTrue(
            "the voice sheet stopped showing where the voice goes, so the mic opens unexplained: the " +
                "register's ACCEPT names this sheet, not the sign-in door",
            sheet.contains("micRouteNoticeFa()"),
        )
        val noticeAt = sheet.indexOf("micRouteNoticeFa()")
        val sampleAt = sheet.indexOf("onSpeakSample(sampleText)")
        assertTrue(
            "the route notice moved below the buttons that open audio; a user has to read it first",
            sampleAt < 0 || noticeAt in 0 until sampleAt,
        )
    }

    /**
     * WIRING, read off the source: the door must ask for the state rather than pass a literal, which is
     * how the old code asserted an offline package it never checked.
     */
    @Test
    fun theGuestDoorAsksForTheRouteInsteadOfHardCodingOne() {
        val note = bodyOf(DOOR, "private fun GuestScopeNote() {")

        assertTrue(
            "the door no longer builds its promise from the route the app holds; it is back to asserting " +
                "a fixed case",
            note.contains("guestScopeNoteFa(currentRecogniserRoute())"),
        )
        listOf("guestScopeNoteFa(true)", "guestScopeNoteFa(false)").forEach { hardcoded ->
            assertFalse("the door hard-codes a route it did not measure: $hardcoded", note.contains(hardcoded))
        }
    }

    // ---- helpers, mirroring the house style of ReceiptAnswerTruncationTest -----------------

    /** Resolves a production source file or throws: a source check must not pass by reading nothing. */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} - this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    /** One function's body, comments dropped, so a promise cannot be satisfied by prose. */
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match could " +
                "be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val open = code.indexOf('{', code.indexOf(signature))
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            when (code[cursor]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return code.substring(open + 1, cursor)
                        .lineSequence()
                        .map { it.trim() }
                        .filterNot {
                            it.startsWith("//") || it.startsWith("/*") || it.startsWith("*")
                        }
                        .joinToString("\n")
                }
            }
            cursor++
        }
        throw IllegalStateException("no closing brace for $signature in $relativePath")
    }

    private companion object {
        const val SHEET = "ui/components/VoiceCustomizationSheet.kt"
        const val DOOR = "ui/screens/LoginScreen.kt"

        /** "Google" as the door's own tag spells it - must not appear on an unmeasured branch. */
        const val GOOGLE_ENGINE_TAG = "Google online speech recognition"

        /** The other branch's tag, so the two cannot silently become one sentence. */
        const val OFFLINE_PACKAGE_TAG = "offline speech package"

        /** The locale the recogniser is asked in, from `SpeechHelper.PersianTag`. */
        const val LOCALE_TAG = "fa-IR"

        /** "nemiporsad" - does not ask. */
        val NOT_ASKED_CLAUSE = faText(
            0x0646, 0x0645, 0x06CC, 0x200C, 0x067E, 0x0631, 0x0633, 0x062F,
        )

        /** "kadam motor" - which engine. */
        val WHICH_ENGINE_CLAUSE = faText(
            0x06A9, 0x062F, 0x0627, 0x0645, 0x0020, 0x0645, 0x0648, 0x062A, 0x0648, 0x0631,
        )

        /** "momken ast" - it may. */
        val MAY_CLAUSE = faText(
            0x0645, 0x0645, 0x06A9, 0x0646, 0x0020, 0x0627, 0x0633, 0x062A,
        )

        /** "internet" in Persian script - the route the user is being warned about. */
        val INTERNET_CLAUSE = faText(
            0x0627, 0x06CC, 0x0646, 0x062A, 0x0631, 0x0646, 0x062A,
        )
    }
}

/** Builds Persian from codepoints so this file stays pure ASCII and a guard cannot match a mangled shape. */
private fun faText(vararg codepoints: Int): String = String(codepoints.map { it.toChar() }.toCharArray())
