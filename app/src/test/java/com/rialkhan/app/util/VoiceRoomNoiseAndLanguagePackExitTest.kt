package com.rialkhan.app.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-40 and the speech half of B-53, both decided by selectors that live in `SpeechHelper.kt` rather
 * than on an Android surface, so a bare JVM can judge them.
 *
 * B-40 was measured with the voice sheet open: the conversation count went 1 -> 2 -> 3 while nobody
 * spoke, on two strings the recogniser built out of room murmur, each later labelled as a question the
 * user had asked (`docs/reports/raw/step29-18-voice-open.xml`, `step29-21-voice-closed.xml`). The
 * survey citation was `SpeechHelper.kt`'s `transcriptFlow`, which read `firstOrNull()` and sent it, with no test on the
 * words and no look at what the engine had already reported.
 *
 * **The confidence and noise-floor gate is real and provisional.** [transcriptionRejection] reads the
 * engine's own reported confidence (`SpeechRecognizer.CONFIDENCE_SCORES` from the results bundle) and
 * the session's peak `onRmsChanged` level (`peakRmsDb` in `transcriptFlow`), and refuses a result as
 * [TranscriptionRejection.LowConfidenceOrNoise] when a reported score is below
 * [MinimumConfidenceScore] or a reported peak is below [MinimumPeakRmsDb]. Both thresholds are
 * provisional pending calibration on the owner's handset (remediation step 5). When the device reports
 * neither figure (`null`), short valid speech is not blocked: metadata absent never gates content.
 * Murmur that the engine spells as real words *with a healthy confidence and peak* is still not
 * separable by wording alone, so this file pins the blank, errored, low-confidence and noise-floor
 * refusals, not a content-length or deny-list rule.
 *
 * B-53's speech half is the opposite failure: an instruction with no route. `FallbackLanguage` told the
 * user to load the Persian pack in the engine's settings while the sheet built no Intent at all, and
 * the same init callback answered a refused fa-IR by switching the engine to an Arabic locale — a
 * substitution no ear could hear (`ttsReady` is false on that branch, so `speak` returns first) under a
 * state the user reads as Persian speech. The Arabic call is gone, not relabelled;
 * [voiceSettingsAction] names the control, and the sheet owes the user a visible failure when the page
 * does not exist.
 *
 * Deliberate breaks, one per item, and they do not redden each other's guard:
 *  1. B-40 (the named break) — delete `rawTranscript.isNullOrBlank() -> TranscriptionRejection.
 *     NothingRecognised` from the gate: [aTranscriptionWithNoWordsIsRefused] reddens on all four
 *     fixtures and [everyRefusalSaysInWordsThatNothingWasSent] reddens because there is no refusal
 *     left to word. No B-53 case moves;
 *  2. B-53 (the named break) — make [voiceSettingsAction] answer `None` for `FallbackLanguage`: only
 *     [theFallbackLanguageStateNamesARealWayOutOfTheDeadEnd] reddens;
 *  3. B-53 — answer `OpenTtsSettings` for every state: [aStateWithNothingToInstallOffersNoControl]
 *     reddens while the named break above stays green;
 *  4. B-53 — put the Arabic `setLanguage` back: [theSpeechEngineIsNeverQuietlySwitchedToArabic]
 *     reddens twice (the literal and the call count);
 *  5. B-40 — route `onResults` back to a bare `trySend` so the gate call leaves the callback:
 *     [theRecogniserCallbackHandsItsResultToTheGate] reddens and cases 1-4 stay green, which is
 *     exactly how B-44 was found: a right rule with nothing calling it.
 *
 * No Persian is typed into this file. Every phrase a case pins is written as codepoint escapes and
 * checked against the production constants, never against a copy retyped here, because Write and Edit
 * have been measured silently corrupting RTL text in this repo (`tools/rtl_integrity.py`).
 */
class VoiceRoomNoiseAndLanguagePackExitTest {

    private val states = SpeechHelper.VoiceAvailability.entries
    private val NotChecked = SpeechHelper.VoiceAvailability.NotChecked
    private val Unavailable = SpeechHelper.VoiceAvailability.Unavailable
    private val PersianReady = SpeechHelper.VoiceAvailability.PersianReady
    private val FallbackLanguage = SpeechHelper.VoiceAvailability.FallbackLanguage

    // ---- B-40: what may become the user's question ---------------------------------------

    /** The named break for B-40. Four spellings of "no words", one refusal each. */
    @Test
    fun aTranscriptionWithNoWordsIsRefused() {
        val fixtures = listOf<String?>(null, "", "   ", "\t\n")

        fixtures.forEach { raw ->
            val label = raw?.toList()?.map { it.code }?.toString() ?: "absent"
            assertEquals(
                "a transcript whose codepoints are $label is not a question; sending it is what " +
                    "filled the conversation with room noise",
                TranscriptionRejection.NothingRecognised,
                transcriptionRejection(raw, null),
            )
        }
    }

    /** A result the engine had already called an error is not a complete result (register wording). */
    @Test
    fun aResultTheEngineAlreadyCalledAnErrorIsRefused() {
        val refusal = requireNotNull(
            transcriptionRejection("words the room produced", ERROR_NO_MATCH),
        ) {
            "error 7 is the engine saying it matched no speech, so whatever its bundle carries after " +
                "that is not a question"
        }
        assertEquals(
            "an errored session must refuse as EngineRefused even when the bundle carries text",
            TranscriptionRejection.EngineRefused,
            refusal,
        )
        assertEquals(
            "no text is strong enough to outrank the engine's own error code $LANGUAGE_UNAVAILABLE",
            TranscriptionRejection.EngineRefused,
            transcriptionRejection("one word", LANGUAGE_UNAVAILABLE),
        )
    }

    /** A short real utterance stays sendable: length is not evidence and must not gate. */
    @Test
    fun aSingleWordUtteranceIsStillTreatedAsAQuestion() {
        listOf("why", "!", "12", "\u06cc\u06a9", "a b c").forEach { raw ->
            assertNull(
                "refusing the fragment \"$raw\" gates on length, which the brief rules out: one word " +
                    "may well be the question",
                transcriptionRejection(raw, null),
            )
        }
    }

    /**
     * The gate's whole refusal set and nothing else: the three measured refusals — blank, engine
     * error, and the provisional low-confidence / noise-floor gate. A fourth refusal would have to
     * arrive with a measurement, which is the discipline this case exists to keep.
     */
    @Test
    fun onlyTheThreeMeasuredCasesAreRefusals() {
        assertEquals(
            "the refusal set changed without a measurement behind the change: " +
                TranscriptionRejection.entries.joinToString(),
            listOf(
                TranscriptionRejection.NothingRecognised,
                TranscriptionRejection.EngineRefused,
                TranscriptionRejection.LowConfidenceOrNoise,
            ),
            TranscriptionRejection.entries.toList(),
        )
        var refused = 0
        (1..40).forEach { count ->
            if (transcriptionRejection("word ".repeat(count).trim(), null) != null) refused++
        }
        assertEquals("no content-length rule may refuse a transcript: $refused of 40 refused", 0, refused)
    }

    /** B-39/B-58 — a reported confidence below the provisional threshold is a refusal. */
    @Test
    fun aResultTheEngineHeardWithoutEnoughConfidenceIsRefused() {
        assertEquals(
            "the provisional confidence threshold moved without the handset calibration",
            PROVISIONAL_MIN_CONFIDENCE,
            MinimumConfidenceScore,
            0f,
        )
        listOf(0.2f, 0.44f).forEach { score ->
            assertEquals(
                "a result scored $score, under $MinimumConfidenceScore, is noise rather than a question",
                TranscriptionRejection.LowConfidenceOrNoise,
                transcriptionRejection("real words", null, score),
            )
        }
        listOf(MinimumConfidenceScore, 0.9f, 1f).forEach { score ->
            assertNull(
                "a result scored $score, at or above $MinimumConfidenceScore, must pass the gate",
                transcriptionRejection("real words", null, score),
            )
        }
    }

    /** B-39/B-58 — a session whose loudest reported frame stayed under the noise floor is a refusal. */
    @Test
    fun aSessionWhosePeakNeverRoseAboveTheNoiseFloorIsRefused() {
        assertEquals(
            "the provisional peak RMS threshold moved without the handset calibration",
            PROVISIONAL_MIN_PEAK_RMS,
            MinimumPeakRmsDb,
            0f,
        )
        listOf(-2f, -0.1f).forEach { peak ->
            assertEquals(
                "a session whose peak was $peak dB, under $MinimumPeakRmsDb, never carried a speech peak",
                TranscriptionRejection.LowConfidenceOrNoise,
                transcriptionRejection("real words", null, null, peak),
            )
        }
        listOf(MinimumPeakRmsDb, 3f).forEach { peak ->
            assertNull(
                "a session whose peak was $peak dB, at or above $MinimumPeakRmsDb, must pass the gate",
                transcriptionRejection("real words", null, null, peak),
            )
        }
    }

    /** B-39/B-58 — absent metadata (`null`, `null`) or Android's `-1f` unavailable sentinel never blocks short valid speech. */
    @Test
    fun absentConfidenceAndPeakNeverBlockShortValidSpeech() {
        listOf("why", "!", "12", "\u06cc\u06a9", "a b c").forEach { raw ->
            assertNull(
                "the device reported no confidence and no RMS for \"$raw\"; absent metadata must not gate content",
                transcriptionRejection(raw, null, null, null),
            )
            assertNull(
                "Android SpeechRecognizer uses -1f when confidence is unavailable for \"$raw\"; must not refuse",
                transcriptionRejection(raw, null, -1f, null),
            )
            assertNull(
                "NaN confidence must be treated as unavailable for \"$raw\"; must not refuse",
                transcriptionRejection(raw, null, Float.NaN, null),
            )
        }
        val onResults = bodyOf(SPEECH, "override fun onResults(results: Bundle?) {")
        assertTrue(
            "onResults must drop negative confidence sentinels (< 0f) before passing to the gate",
            onResults.contains("it < 0f"),
        )
    }

    /** The engine's own error and a blank transcript outrank the confidence and peak gates. */
    @Test
    fun theEngineVerdictOutranksTheConfidenceAndPeakGates() {
        assertEquals(
            "an engine error with a low score and a noise-floor peak is still EngineRefused",
            TranscriptionRejection.EngineRefused,
            transcriptionRejection("real words", ERROR_NO_MATCH, 0.1f, -2f),
        )
        assertEquals(
            "a blank transcript with a low score and a noise-floor peak is still NothingRecognised",
            TranscriptionRejection.NothingRecognised,
            transcriptionRejection("   ", null, 0.1f, -2f),
        )
    }

    /** Either the confidence gate or the peak gate can refuse on its own. */
    @Test
    fun eitherTheConfidenceOrThePeakGateCanRefuseOnItsOwn() {
        assertEquals(
            "low confidence with a healthy peak must still be refused",
            TranscriptionRejection.LowConfidenceOrNoise,
            transcriptionRejection("real words", null, MinimumConfidenceScore - 0.01f, 3f),
        )
        assertEquals(
            "healthy confidence with a noise-floor peak must still be refused",
            TranscriptionRejection.LowConfidenceOrNoise,
            transcriptionRejection("real words", null, 0.9f, MinimumPeakRmsDb - 0.1f),
        )
    }

    /** B-39/B-58 — the new refusal is its own visible sentence, with the nothing-sent clause. */
    @Test
    fun theLowConfidenceRefusalIsItsOwnSentence() {
        val low = transcriptionRejectionMessageFa(TranscriptionRejection.LowConfidenceOrNoise)
        val nothing = transcriptionRejectionMessageFa(TranscriptionRejection.NothingRecognised)
        val incomplete = transcriptionRejectionMessageFa(TranscriptionRejection.EngineRefused)

        assertFalse("the new refusal repeats the nothing-recognised sentence: $low", low == nothing)
        assertFalse("the new refusal repeats the engine-error sentence: $low", low == incomplete)
        assertTrue("the new refusal must say nothing reached the conversation: $low",
            low.contains(NOTHING_SENT_CLAUSE))
        assertTrue("the new refusal must start with its own production clause: $low",
            low.startsWith(LowConfidenceOrNoiseFa))
    }

    /**
     * B-39/B-58 — the gate is worth nothing unless the recogniser callback feeds it the engine's
     * confidence score and the session's peak RMS. Slices `onResults` and `onRmsChanged` off disk.
     */
    @Test
    fun theRecogniserCallbackFeedsConfidenceAndPeakToTheGate() {
        val onResults = bodyOf(SPEECH, "override fun onResults(results: Bundle?) {")
        val onRmsChanged = bodyOf(SPEECH, "override fun onRmsChanged(rmsdB: Float) {")
        val source = sourceOf(SPEECH).readText()

        assertTrue("onResults no longer reads SpeechRecognizer.CONFIDENCE_SCORES",
            onResults.contains("SpeechRecognizer.CONFIDENCE_SCORES"))
        assertTrue("onResults must extract the score with Bundle.getFloatArray",
            onResults.contains("getFloatArray("))
        assertTrue(
            "the callback must hand confidence and peak to the gate in the same call",
            onResults.contains(
                "transcriptionRejection(words, engineReportedError, confidenceScore, peakRmsDb)",
            ),
        )
        assertTrue("onRmsChanged must record the session's peak RMS",
            onRmsChanged.contains("peakRmsDb = rmsdB"))
        assertFalse(
            "Bundle has no getFloatArrayList; the score array is read with getFloatArray",
            source.contains("getFloatArrayList("),
        )
    }

    /** B-40's other half: a refusal the user never sees is the same silent drop as B-30 and T-22. */
    @Test
    fun everyRefusalSaysInWordsThatNothingWasSent() {
        TranscriptionRejection.entries.forEach { refusal ->
            val text = requireNotNull(transcriptionRejectionMessageFa(refusal))

            assertTrue(
                "$refusal must tell the user nothing reached the conversation, not merely that speech " +
                    "failed: $text",
                text.contains(NOTHING_SENT_CLAUSE),
            )
            assertTrue("$refusal reads as a shrug (${text.length} codepoints): $text",
                text.length <= MAX_BANNER_LENGTH)
            assertFalse("$refusal left a doubled space behind: $text", text.contains("  "))
            assertFalse("$refusal shows a raw engine code to the user: $text",
                text.any { it in '0'..'9' })
            assertFalse("$refusal names a language the user is not being switched to: $text",
                text.contains(ARABIC_WORD))
            assertFalse("$refusal claims a question was recorded: $text", text.contains(QUESTION_ASKED))
        }
    }

    /** The two refusals are two facts; collapsing them re-opens the "why is nothing there" question. */
    @Test
    fun theTwoRefusalsAreWordedAsTwoFacts() {
        val nothing = transcriptionRejectionMessageFa(TranscriptionRejection.NothingRecognised)
        val incomplete = transcriptionRejectionMessageFa(TranscriptionRejection.EngineRefused)

        assertFalse("both refusals say the same thing, so one of them is dead text: $nothing",
            nothing == incomplete)
        assertTrue("nothing-recognised must reuse the engine's own phrase: $nothing",
            nothing.startsWith(NOT_RECOGNISED_CLAUSE))
        assertTrue("an incomplete result must be named as the recogniser's own failure: $incomplete",
            incomplete.startsWith(RECOGNISER_PREFIX))
    }

    /**
     * The decision is worth nothing unless the recogniser callback runs it. This slices the callback
     * body off disk, the same shape `ReceiptAnswerTruncationTest` uses to prove a rule is reachable.
     */
    @Test
    fun theRecogniserCallbackHandsItsResultToTheGate() {
        val body = bodyOf(SPEECH, "override fun onResults(results: Bundle?) {")

        assertTrue("onResults no longer asks the gate whether it may send at all",
            body.contains("transcriptionRejection("))
        assertTrue(
            "a refusal must reach the user through the exception the voice panel already prints",
            body.contains("transcriptionRejectionMessageFa(") && body.contains("VoiceInputException("),
        )
        assertFalse("the ungated send is back: a bundle result goes straight to the conversation",
            Regex("firstOrNull\\(\\)[\\s\\S]{0,80}?let \\{ trySend").containsMatchIn(body))
    }

    // ---- B-53: the dead end gets a door, and the substitution goes -----------------------

    /** The named break for B-53. */
    @Test
    fun theFallbackLanguageStateNamesARealWayOutOfTheDeadEnd() {
        assertEquals(
            "FallbackLanguage tells the user to load the Persian pack and then offers no way there: " +
                "that dead end is the row",
            VoiceSettingsAction.OpenTtsSettings,
            voiceSettingsAction(FallbackLanguage),
        )
    }

    /** A press with nothing to install must not be offered, or the control is noise. */
    @Test
    fun aStateWithNothingToInstallOffersNoControl() {
        listOf(PersianReady, NotChecked).forEach { state ->
            assertEquals(
                "$state has no missing engine and no missing voice, so no control may claim there is " +
                    "one to fix",
                VoiceSettingsAction.None,
                voiceSettingsAction(state),
            )
        }
    }

    /** "No engine at all" and "no Persian voice" stay different advice but need the same door. */
    @Test
    fun theMissingEngineAlsoGetsAWayOut() {
        assertEquals(
            "Unavailable says install an engine in settings and offers no settings",
            VoiceSettingsAction.OpenTtsSettings,
            voiceSettingsAction(Unavailable),
        )
        states.filter { voiceAvailabilityMessage(it) == null }.forEach { state ->
            assertEquals(
                "only a state that says nothing on screen may also offer no control: $state",
                VoiceSettingsAction.None,
                voiceSettingsAction(state),
            )
        }
    }

    /** The action string is the published AOSP page the register names, not one this app invented. */
    @Test
    fun theSettingsActionIsThePublishedTtsPage() {
        assertEquals(
            "the jump target moved away from the AOSP Text-to-speech page `docs/ISSUES.md` B-53 names",
            EXPECTED_TTS_ACTION,
            TtsSettingsAction,
        )
        assertTrue("an implicit intent with a blank action opens nothing", TtsSettingsAction.isNotBlank())
    }

    /**
     * B-53's silent substitution: the fallback branch used to set an Arabic locale under a state the
     * UI reads as Persian speech, and `ttsReady` was false, so only the claim was ever real. Dropped
     * rather than relabelled — the one surviving `setLanguage` is the fa-IR request.
     */
    @Test
    fun theSpeechEngineIsNeverQuietlySwitchedToArabic() {
        val source = sourceOf(SPEECH).readText()

        assertFalse(
            "an Arabic locale is set on the engine again: a wrong-language substitution under a state " +
                "named for Persian is the class this register keeps closing",
            source.contains(ARABIC_LOCALE_CALL),
        )
        assertEquals(
            "exactly one setLanguage call may remain in this file, and it must be the Persian one",
            1,
            Regex("setLanguage\\(").findAll(source).count(),
        )
        assertTrue("the surviving call must pass the fa-IR locale",
            source.contains("setLanguage(PersianLocale)"))
    }

    /** The control's own wording: it must say open, and it must say whose settings. */
    @Test
    fun theControlIsLabelledAsTheJumpItMakes() {
        assertTrue("the label lost the verb, so it names a place instead of a trip: " +
            OpenTtsSettingsLabelFa, OpenTtsSettingsLabelFa.contains(OPEN_VERB_CLAUSE))
        assertTrue("the label must name the speech engine's settings, not the app's: " +
            OpenTtsSettingsLabelFa, OpenTtsSettingsLabelFa.contains(TTS_SETTINGS_PHRASE))
    }

    /**
     * A control that does nothing is worse than the text it replaced, so a failed jump says so — and
     * keeps the instruction the banner was already giving, because the page may be absent while the
     * language pack still is not.
     */
    @Test
    fun aFailedJumpStillLeavesTheUserAnInstruction() {
        assertTrue("the failure banner must admit the page did not open: $TtsSettingsPageFailedFa",
            TtsSettingsPageFailedFa.contains(NOT_OPENED_CLAUSE))
        assertTrue("and it must not stop there; loading the pack has to stay told: " +
            TtsSettingsPageFailedFa, TtsSettingsPageFailedFa.endsWith(LOAD_PACK_CLAUSE))
        assertTrue("the failure banner is too long for a sheet already carrying five controls " +
            "(${TtsSettingsPageFailedFa.length} codepoints)", TtsSettingsPageFailedFa.length <= MAX_BANNER_LENGTH)
    }

    // ---- the wording hazard -------------------------------------------------------------

    /**
     * TalkBack reads both refusals, the label and the failure banner aloud, so one injected non-Arabic
     * codepoint is an audible defect no diff shows. Allowed: Arabic script U+0600-U+06FF (which covers
     * the Persian letters, U+061B and U+060C, ezafe and kasra), ZWNJ U+200C, and ASCII punctuation.
     */
    @Test
    fun everyNewUserFacingStringIsPersianScriptOnly() {
        val strings = TranscriptionRejection.entries.map { transcriptionRejectionMessageFa(it) } +
            listOf(OpenTtsSettingsLabelFa, TtsSettingsPageFailedFa, NothingReachedConversationFa)

        strings.forEach { text ->
            text.forEach { char ->
                assertTrue(
                    "U+${char.code.toString(16).uppercase().padStart(4, '0')} sits outside Arabic " +
                        "script inside: $text",
                    char in '\u0600'..'\u06ff' || char == '\u200c' || char in ALLOWED_ASCII,
                )
            }
            assertFalse("a collapsed ZWNJ left two spaces behind: $text", text.contains("  "))
        }
    }

    // ---- helpers, mirroring the house style of ReceiptAnswerTruncationTest ----------------

    /** Resolves a production source file or throws: a source check must not pass by reading nothing. */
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

    /**
     * One function body, sliced from its signature to the brace that closes it, with comment lines
     * dropped so a promise cannot be satisfied by prose written beside the code.
     */
    private fun bodyOf(relativePath: String, signature: String): String {
        val source = sourceOf(relativePath).readText()
        val hits = Regex(Regex.escape(signature)).findAll(source).toList()
        assertEquals(
            "$signature must appear exactly once in $relativePath for this slice to mean anything " +
                "(found ${hits.size})",
            1,
            hits.size,
        )
        val start = source.indexOf(signature) + signature.length
        var depth = 1
        var end = start
        while (end < source.length && depth > 0) {
            when (source[end]) {
                '{' -> depth++
                '}' -> depth--
            }
            end++
        }
        assertTrue("the body of $signature never closed in $relativePath", depth == 0)
        return source.substring(start, end - 1)
            .lines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")
    }

    companion object {
        private const val SPEECH = "util/SpeechHelper.kt"

        /** `SpeechRecognizer.ERROR_NO_MATCH` and `ERROR_LANGUAGE_UNAVAILABLE`, as measured on the phone. */
        private const val ERROR_NO_MATCH = 7
        private const val LANGUAGE_UNAVAILABLE = 12

        /** The action `docs/ISSUES.md` B-53 names; typed as ASCII so no glyph can drift into it. */
        private const val EXPECTED_TTS_ACTION = "com.android.settings.TTS_SETTINGS"

        /** The removed substitution, written without typing the word for the language anywhere. */
        private val ARABIC_LOCALE_CALL = "forLanguageTag(" + "\"ar\"" + ")"

        /** B-40: nothing was sent to the conversation. The clause every refusal has to carry. */
        private const val NOTHING_SENT_CLAUSE =
            "\u0686\u06cc\u0632\u06cc \u0628\u0647 \u06af\u0641\u062a\u06af\u0648 \u0641\u0631\u0633\u062a" +
                "\u0627\u062f\u0647 \u0646\u0634\u062f"

        /** The engine's own words, reused by production instead of retyped here. */
        private const val NOT_RECOGNISED_CLAUSE =
            "\u0635\u062f\u0627\u06cc \u0634\u0645\u0627 \u0634\u0646\u0627\u0633\u0627\u06cc\u06cc \u0646\u0634" +
                "\u062f\u061b"

        /** The speech recogniser, named in the refusal as the thing that failed. */
        private const val RECOGNISER_PREFIX =
            "\u0645\u0648\u062a\u0648\u0631 \u062a\u0634\u062e\u06cc\u0635 \u06af\u0641\u062a\u0627\u0631"

        /** The verb that makes the control a trip and not a place. */
        private const val OPEN_VERB_CLAUSE = "\u0628\u0627\u0632 \u06a9\u0631\u062f\u0646"

        /** The speech engine's settings, taken from the banner the sheet already shows. */
        private const val TTS_SETTINGS_PHRASE =
            "\u062a\u0646\u0638\u06cc\u0645\u0627\u062a \u0645\u0648\u062a\u0648\u0631 \u06af\u0641\u062a\u0627\u0631"

        /** The admission that the page did not open, said before any advice. */
        private const val NOT_OPENED_CLAUSE = "\u0628\u0627\u0632 \u0646\u0634\u062f\u061b"

        /** Load the Persian language pack in the system settings: what survives a failed jump. */
        private const val LOAD_PACK_CLAUSE =
            "\u0628\u0633\u062a\u0647\u0654 \u0632\u0628\u0627\u0646 \u0641\u0627\u0631\u0633\u06cc \u0631\u0627 " +
                "\u062f\u0631 \u062a\u0646\u0638\u06cc\u0645\u0627\u062a \u0633\u06cc\u0633\u062a\u0645 \u0628" +
                "\u0627\u0631\u06af\u06cc\u0631\u06cc \u06a9\u0646\u06cc\u062f."

        /** The Arabic language name: no refusal may blame a language nobody switched to. */
        private const val ARABIC_WORD = "\u0639\u0631\u0628"

        /** "you asked": a refusal must never read as though a question had been recorded. */
        private const val QUESTION_ASKED = "\u067e\u0631\u0633\u06cc\u062f\u06cc\u062f"

        private const val ALLOWED_ASCII = " .,:;-()!?'"
        private const val MAX_BANNER_LENGTH = 160

        /** The provisional gates from `SpeechHelper.kt`, pinned so a silent retune is visible. */
        private const val PROVISIONAL_MIN_CONFIDENCE = 0.45f
        private const val PROVISIONAL_MIN_PEAK_RMS = 0f
    }
}
