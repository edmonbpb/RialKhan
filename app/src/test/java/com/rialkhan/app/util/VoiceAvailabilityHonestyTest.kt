package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-22 — «صدا در دسترس نیست» had no consumer. [SpeechHelper.voiceAvailability] did record that the
 * engine could not read (the init callback failing, `setLanguage(fa-IR)` being refused, and [SpeechHelper.speak]
 * returning before it speaks), but nothing on screen read it, so pressing «خوانش نمونه» in
 * `VoiceCustomizationSheet` was answered with silence and no explanation of what was missing.
 *
 * The fix is a rule, and the rule is asserted whole here: **no state that cannot produce a reading
 * is allowed to be quiet about it** ([silenceIsAlwaysExplained]). Plain JUnit, no Robolectric, no
 * device — the decision was factored out of the composable into the pure
 * [voiceAvailabilityMessage] in `SpeechHelper.kt`, which takes the state constructed below and
 * the sheet only renders. Its old companion `voiceReadingPossible` was deleted on 2026-10-19
 * with the sample-read button it existed for: with that button gone, no production code asks
 * whether a press can make a sound, and the amount is voiced online with the user's own key.
 *
 * Every needle below is written as `\uXXXX` escapes on purpose: Write and Edit can inject a wrong
 * codepoint into RTL prose and still report success (`tools/rtl_integrity.py` exists for exactly
 * that), so an assertion states the required codepoints instead of a shape on screen. Only the
 * product strings quoted in this comment are literal Persian, and they are the ones the tool reads
 * back from disk; [everyMessageIsPersianScriptOnly] then re-checks the strings that reach the user.
 */
class VoiceAvailabilityHonestyTest {

    private val states = SpeechHelper.VoiceAvailability.entries
    private val NotChecked = SpeechHelper.VoiceAvailability.NotChecked
    private val Unavailable = SpeechHelper.VoiceAvailability.Unavailable
    private val PersianReady = SpeechHelper.VoiceAvailability.PersianReady
    private val FallbackLanguage = SpeechHelper.VoiceAvailability.FallbackLanguage

    // ---- the defect, as an invariant -------------------------------------------------------

    /**
     * The one-line version of T-22: a state that cannot make a sound has to say so.
     *
     * Held on the message table itself since 2026-10-19. It used to ask `voiceReadingPossible` whether
     * the state could read, and that helper was deleted with the sample-read button it existed for;
     * the rule it protected does not depend on the helper, because the one state that CAN read
     * (PersianReady) is exactly the one state that owes nothing.
     */
    @Test
    fun silenceIsAlwaysExplained() {
        states.forEach { state ->
            if (state == PersianReady) {
                assertNull("$state can read aloud, so nothing may be claimed about it", voiceAvailabilityMessage(state))
            } else {
                assertNotNull(
                    "$state cannot read aloud, which is the silence T-22 was filed for",
                    voiceAvailabilityMessage(state),
                )
            }
        }
    }

    // 2026-10-19: `onlyAPersianVoiceReadyToSpeakLooksPressable` is gone with `voiceReadingPossible`.
    // Its subject asked which states count as readable, and no production code asks that any more —
    // a rule kept only by its own test is the dead pipe this repository refuses. The rule that
    // survives is the one case above, now stated against the message table directly.

    // ---- the distinction the code really makes ---------------------------------------------

    /**
     * `Unavailable` is the init callback reporting no usable engine at all; `FallbackLanguage` is an
     * engine that came up and refused fa-IR (SpeechHelper.kt sets Arabic and stays quiet, it does
     * not read Persian). The two sentences must stay two, because what the user has to do differs:
     * install an engine, or install the Persian voice onto the engine already installed.
     */
    @Test
    fun noEngineAndNoPersianVoiceAreNotFoldedIntoOneMessage() {
        val noEngine = requireNotNull(voiceAvailabilityMessage(Unavailable))
        val noPersianVoice = requireNotNull(voiceAvailabilityMessage(FallbackLanguage))

        assertNotEquals(noEngine, noPersianVoice)
        assertTrue("the missing engine must be named as unavailable: $noEngine", noEngine.contains(NO_ENGINE_PHRASE))
        assertFalse(
            "an engine that exists must never be reported as missing: $noPersianVoice",
            noPersianVoice.contains(NO_ENGINE_PHRASE),
        )
        assertTrue("only the missing-voice case may name Persian: $noPersianVoice", noPersianVoice.contains(PERSIAN_VOICE_PHRASE))
        assertFalse(noEngine.contains(PERSIAN_VOICE_PHRASE))
    }

    /** Still initialising is not a fault, so it must not send the user off to install anything. */
    @Test
    fun stillCheckingIsNotReportedAsAMissingEngine() {
        val text = requireNotNull(voiceAvailabilityMessage(NotChecked))

        assertFalse("$text asks for settings before the engine answered", text.contains(SETTINGS_WORD))
        assertFalse("$text asks for an install before the engine answered", text.contains(INSTALL_WORD))
        assertFalse(text.contains(NO_ENGINE_PHRASE))
    }

    /** Both dead ends are advice the user can act on, not just a shrug in Persian. */
    @Test
    fun aDeadEngineSaysWhereToDoSomethingAboutIt() {
        listOf(Unavailable, FallbackLanguage).forEach { state ->
            val text = requireNotNull(voiceAvailabilityMessage(state))

            assertTrue("$state must name the place to fix it: $text", text.contains(SETTINGS_WORD))
        }
    }

    /** Three quiet states, three different sentences; a collapse would re-open T-22. */
    @Test
    fun everyQuietStateHasItsOwnMessage() {
        val messages = states.mapNotNull { voiceAvailabilityMessage(it) }

        assertTrue(
            "exactly one state may say nothing: ${states.size} states, ${messages.size} messages",
            messages.size == states.size - 1,
        )
        assertEquals(messages.size, messages.distinct().size)
    }

    /** A sheet banner, not a paragraph — the sheet already carries five controls. */
    @Test
    fun everyMessageFitsOneBanner() {
        states.forEach { state ->
            val text = voiceAvailabilityMessage(state) ?: return@forEach

            assertTrue("$state is too long for a banner (${text.length}): $text", text.length <= MAX_BANNER_LENGTH)
        }
    }

    // ---- the wording hazard --------------------------------------------------------------

    /**
     * TalkBack reads this banner to a low-vision user, so one injected non-Arabic codepoint is a
     * visible and audible defect that a diff cannot show. Allowed: Arabic script U+0600–U+06FF
     * (which covers the Persian letters, «؛» U+061B and «،» U+060C), ZWNJ U+200C, and plain ASCII
     * punctuation.
     */
    @Test
    fun everyMessageIsPersianScriptOnly() {
        states.forEach { state ->
            val text = voiceAvailabilityMessage(state) ?: return@forEach

            text.forEach { char ->
                assertTrue(
                    "$state carries U+${char.code.toString(16).uppercase().padStart(4, '0')} outside Arabic script: $text",
                    char in '\u0600'..'\u06ff' || char == '\u200c' || char in ALLOWED_ASCII,
                )
            }
        }
    }

    /** ZWNJ is the character editors drop first; if a message ever uses it, it must stay real. */
    @Test
    fun noMessageCollapsedZwnjIntoADoubleSpace() {
        states.forEach { state ->
            val text = voiceAvailabilityMessage(state) ?: return@forEach

            assertFalse("$state lost a ZWNJ inside a word: $text", text.contains("  "))
        }
    }

    companion object {
        /** «در دسترس نیست» — the missing-engine claim, the very phrase T-22 says nobody read. */
        private const val NO_ENGINE_PHRASE = "\u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a"

        /** «فارسی» — legal only where the engine exists and the Persian voice does not. */
        private const val PERSIAN_VOICE_PHRASE = "\u0641\u0627\u0631\u0633\u06cc"

        /** «تنظیمات» — system settings, the actionable half of both dead-end messages. */
        private const val SETTINGS_WORD = "\u062a\u0646\u0638\u06cc\u0645\u0627\u062a"

        /** «نصب» — install, meaningless while the engine is still coming up. */
        private const val INSTALL_WORD = "\u0646\u0635\u0628"

        private const val ALLOWED_ASCII = " .,:;-()!?'"
        private const val MAX_BANNER_LENGTH = 180
    }
}
