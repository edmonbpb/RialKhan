package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * B-24 — «اگر زنگ روی دستگاهی کار نکند، برنامه هیچ‌چیز نمی‌گوید». Three exits of
 * [ChimePlayer.renderAndPlay] (`getMinBufferSize` answering zero or less, a track that never reached
 * `STATE_INITIALIZED`, and the `catch (t: Throwable)` that used to leave only a comment) were silent,
 * so a user pressing «پخش زنگ آزمایش» and hearing nothing could not tell a refused audio system from
 * a muted speaker.
 *
 * The rule is asserted whole here: **every exit names itself, and only the exit that ran can name
 * itself** ([everySilentExitGetsItsOwnName]). Plain JUnit, no Robolectric, no device — the
 * classification was factored out into the pure [chimeOutcomeOf] and the pure
 * [chimeOutcomeMessageFa], so the composable only renders what the attempt produced.
 *
 * Every Persian needle below is written as `\uXXXX` escapes on purpose: Write and Edit can inject a
 * wrong codepoint into RTL prose and still report success (`tools/rtl_integrity.py` exists for that),
 * so an assertion states the required codepoints instead of a shape on screen. [foldForeignSpellings]
 * normalises the two yeh/kaf spellings first, so a needle cannot pass merely because the product
 * string happens to use the other one. Only the strings quoted in this comment are literal Persian,
 * and [everyLineFitsOneBannerAndCarriesNoForeignScript] re-checks what actually reaches the user.
 */
class ChimeOutcomeTest {

    private val outcomes: List<ChimeOutcome> = listOf(
        ChimeOutcome.NotAttempted,
        ChimeOutcome.Played,
        ChimeOutcome.NoBuffer,
        ChimeOutcome.NotInitialised,
        ChimeOutcome.EmptyCue,
        ChimeOutcome.Failed("IllegalStateException"),
    )

    private val failures = listOf(
        ChimeOutcome.NoBuffer,
        ChimeOutcome.NotInitialised,
        ChimeOutcome.EmptyCue,
        ChimeOutcome.Failed("IllegalStateException"),
    )

    // ---- the classification, one case per exit -----------------------------------------------

    /** The three silent doors of B-24 plus the happy path, each from the numbers it really left. */
    @Test
    fun everySilentExitGetsItsOwnName() {
        assertEquals(ChimeOutcome.NoBuffer, chimeOutcomeOf(frames = 15_360, minBuffer = 0))
        assertEquals(ChimeOutcome.NoBuffer, chimeOutcomeOf(frames = 15_360, minBuffer = -1))
        assertEquals(
            "a track that did not initialise (STATE_UNINITIALIZED = 0) is its own reason",
            ChimeOutcome.NotInitialised,
            chimeOutcomeOf(frames = 15_360, minBuffer = 4_096, state = 0),
        )
        assertEquals(
            "zero frames is not a device refusal",
            ChimeOutcome.EmptyCue,
            chimeOutcomeOf(frames = 0, minBuffer = null),
        )
        assertEquals(
            ChimeOutcome.Failed("RuntimeException"),
            chimeOutcomeOf(
                frames = 15_360,
                minBuffer = 4_096,
                state = AUDIO_TRACK_INITIALIZED,
                throwable = RuntimeException("boom"),
            ),
        )
        assertEquals(
            "everything the audio system reported said yes",
            ChimeOutcome.Played,
            chimeOutcomeOf(frames = 15_360, minBuffer = 4_096, state = AUDIO_TRACK_INITIALIZED),
        )
    }

    /**
     * The order the attempt reaches the exits, pinned: a throw outranks the buffer size and the
     * track state it left behind, because the values read at that point belong to a half-built track
     * and are not the reason the chime stopped.
     */
    @Test
    fun aThrowOutranksTheNumbersItLeftBehind() {
        val outcome = chimeOutcomeOf(
            frames = 0,
            minBuffer = 0,
            state = AUDIO_TRACK_INITIALIZED + 1,
            throwable = IllegalStateException("write failed"),
        )

        assertEquals(ChimeOutcome.Failed("IllegalStateException"), outcome)
    }

    /** `getMinBufferSize` refusing is a buffer answer, not a state answer; conflating them misadvises. */
    @Test
    fun aRefusedBufferIsNotReportedAsAnUninitialisedTrack() {
        val outcome = chimeOutcomeOf(frames = 15_360, minBuffer = 0, state = null)

        assertEquals(ChimeOutcome.NoBuffer, outcome)
        assertFalse(outcome is ChimeOutcome.NotInitialised)
    }

    /** No track object at all is the one case that may not be described as playing. */
    @Test
    fun noTrackObjectIsNeverClaimedAsPlayed() {
        val outcome = chimeOutcomeOf(frames = 15_360, minBuffer = 4_096, state = null)

        assertEquals(ChimeOutcome.NotInitialised, outcome)
        assertFalse(outcome is ChimeOutcome.Played)
    }

    /**
     * An audio payload, a file path or a system message must not ride into a UI string: the only
     * thing [ChimeOutcome.Failed] keeps is the class name, so the sensitive part of a throwable is
     * dropped rather than rendered.
     */
    @Test
    fun onlyTheThrowableClassNameTravels() {
        val secretBody = "01001010 48 65 61 72 74  " + "/data/user/0/com.rialkhan.app/files/rialkhan_latest.rkb"
        val outcome = chimeOutcomeOf(
            frames = 15_360,
            minBuffer = 4_096,
            state = AUDIO_TRACK_INITIALIZED,
            throwable = IllegalStateException(secretBody),
        )

        assertEquals("IllegalStateException", (outcome as ChimeOutcome.Failed).throwableName)
        assertFalse(outcome.toString().contains(secretBody))
        assertFalse(requireNotNull(chimeOutcomeMessageFa(outcome)).contains(secretBody))
    }

    // ---- the wording, which is what the user actually reads -----------------------------------

    /** Before any attempt there is nothing to say, so the sheet must stay quiet rather than guess. */
    @Test
    fun nothingIsClaimedBeforeAnAttempt() {
        assertNull(chimeOutcomeMessageFa(ChimeOutcome.NotAttempted))
    }

    /** Five reported states, five different sentences; a collapse would re-open B-24. */
    @Test
    fun everyExitHasItsOwnLine() {
        val lines = outcomes.mapNotNull { chimeOutcomeMessageFa(it) }

        assertEquals(5, lines.size)
        assertEquals(lines.size, lines.distinct().size)
    }

    /** Each failure names the chime as the thing that did not happen — no silent banner. */
    @Test
    fun everyFailureSaysTheChimeDidNotPlay() {
        failures.forEach { outcome ->
            val line = requireNotNull(chimeOutcomeMessageFa(outcome)).foldForeignSpellings()

            assertTrue("$outcome must say the chime did not play: $line", line.contains(DID_NOT_PLAY))
        }
    }

    /**
     * The honesty half of the row. [ChimeOutcome.Played] is only ever produced because the platform
     * accepted and started the track, and nothing in this app knows a sound reached the speaker —
     * B-11 is still waiting on an owner's ear. So the line states acceptance, points at the volume,
     * and must not claim hearing or blame a fault that was not measured.
     */
    @Test
    fun thePlayedClaimIsTheWeakestOneTheCodeCanMake() {
        val line = requireNotNull(chimeOutcomeMessageFa(ChimeOutcome.Played)).foldForeignSpellings()

        assertTrue("the acceptance the code really saw: $line", line.contains(ACCEPTED))
        assertTrue("the start the code really saw: $line", line.contains(STARTED))
        assertTrue("a muted handset needs actionable advice: $line", line.contains(VOLUME_WORD))
        assertFalse("no message may claim a sound was heard: $line", line.contains(HEARD_CLAIM))
        assertFalse("nothing failed, so nothing may be reported as failed: $line", line.contains(DID_NOT_PLAY))
    }

    /** The class name is the only Latin the row earns, and it belongs to the exception exit alone. */
    @Test
    fun theOnlyLatinOnScreenIsTheExceptionClassName() {
        outcomes.forEach { outcome ->
            val line = chimeOutcomeMessageFa(outcome) ?: return@forEach
            val latin = line.count { it in 'A'..'Z' || it in 'a'..'z' }

            if (outcome is ChimeOutcome.Failed) {
                assertTrue("the failing class must be readable: $line", latin > 0)
            } else {
                assertEquals("$outcome must be Persian only ($latin Latin letters): $line", 0, latin)
            }
        }
    }

    /**
     * A sheet banner, not a paragraph — the sheet already carries five controls — and no injected
     * foreign-script character, which is the failure editors produce on RTL prose. Allowed: Arabic
     * script U+0600–U+06FF, ZWNJ U+200C, ASCII, and (for the exception line only) Latin letters.
     */
    @Test
    fun everyLineFitsOneBannerAndCarriesNoForeignScript() {
        outcomes.forEach { outcome ->
            val line = chimeOutcomeMessageFa(outcome) ?: return@forEach

            assertTrue("$outcome is too long for a banner (${line.length}): $line", line.length <= MAX_BANNER_LENGTH)
            line.forEach { char ->
                assertTrue(
                    "$outcome carries U+${char.code.toString(16).uppercase().padStart(4, '0')}: $line",
                    char in '\u0600'..'\u06ff' || char == '\u200c' || char.isAsciiLegal(),
                )
            }
            assertFalse("$outcome lost a ZWNJ inside a word: $line", line.contains("  "))
        }
    }

    // ---- the promise the reading depends on ---------------------------------------------------

    /**
     * B-24 must not cost B-11's guarantee: a chime that fails still hands the cue's completion back,
     * because the reading is queued behind it and a device cannot be allowed to go silent on the
     * amount. This runs the real [ChimePlayer] on a plain JVM, where the platform stub refuses
     * `AudioTrack` — the worst case the row describes — and the callback still arrives.
     *
     * Pinned here is `ChimePlayer`'s own contract. The half that lives in
     * `SpeechHelper.speakWithChime` — the `Handler(Looper.getMainLooper())` post and the
     * `readingSequence` token — needs Android and is **not** covered by this file; it also needs the
     * `android.media` classes to answer, which Robolectric would do and which resolves no jars here.
     */
    @Test
    fun aFailedChimeStillHandsTheReadingOn() {
        val player = ChimePlayer()
        val finished = CountDownLatch(1)

        player.play { finished.countDown() }

        assertTrue("the queued reading never ran after a refused chime", finished.await(5L, TimeUnit.SECONDS))
        val outcome = ChimePlayer.lastAttempt.value
        assertTrue(
            "an attempt did run, so it has to report something: $outcome",
            outcome != ChimeOutcome.NotAttempted,
        )
        assertFalse("the audio system refused this track, so nothing may claim it played: $outcome", outcome is ChimeOutcome.Played)

        player.release()
    }

    /**
     * The state codes the platform fixes, read off android.jar (android-37) and measured on the owner's
     * SM-A155F rather than guessed: STATE_UNINITIALIZED = 0, STATE_INITIALIZED = 1,
     * STATE_NO_STATIC_DATA = 2. A MODE_STATIC track built through AudioTrack.Builder reports 2 right
     * after build() — the buffer is initialised but holds no data until the write that follows — so 2
     * is a usable state for this transfer mode and only 0 (or an undefined value) is a refusal. This
     * case used to assert 2 was NOT Played, which was B-30 itself: the check rejected a good track
     * before the write ever ran, so the chime never played on any device.
     */
    @Test
    fun theInitializedCodeIsTheOneThePlatformDocuments() {
        assertEquals(1, AUDIO_TRACK_INITIALIZED)
        assertEquals(2, AUDIO_TRACK_NO_STATIC_DATA)
        assertEquals(ChimeOutcome.Played, chimeOutcomeOf(frames = 1, minBuffer = 1, state = 1))
        assertEquals(
            ChimeOutcome.Played,
            chimeOutcomeOf(frames = 1, minBuffer = 1, state = AUDIO_TRACK_NO_STATIC_DATA),
        )
        assertFalse(chimeOutcomeOf(frames = 1, minBuffer = 1, state = 0) is ChimeOutcome.Played)
        assertFalse(chimeOutcomeOf(frames = 1, minBuffer = 1, state = 3) is ChimeOutcome.Played)
    }

    /**
     * The pure usability rule [ChimePlayer] now consults instead of the old single-code check: both 1
     * and 2 accept the write, 0 and every other value do not.
     */
    @Test
    fun trackIsUsableAcceptsBothStaticStates() {
        assertTrue(trackIsUsable(AUDIO_TRACK_INITIALIZED))
        assertTrue(trackIsUsable(AUDIO_TRACK_NO_STATIC_DATA))
        assertFalse(trackIsUsable(0))
        assertFalse(trackIsUsable(3))
        assertFalse(trackIsUsable(-1))
    }

    private fun Char.isAsciiLegal(): Boolean = code in 0x20..0x7e

    /** One spelling per letter the editors differ on, so a needle cannot pass by accident. */
    private fun String.foldForeignSpellings(): String = replace('\u064a', '\u06cc').replace('\u0643', '\u06a9')

    companion object {
        /** «پخش نشد» — the failure has to be named as a failure. */
        private const val DID_NOT_PLAY = "\u067e\u062e\u0634 \u0646\u0634\u062f"

        /** «پذیرفت» — what the audio system did, and the strongest claim `Played` may make. */
        private const val ACCEPTED = "\u067e\u0630\u06cc\u0631\u0641\u062a"

        /** «آغاز» — the start of the track, as opposed to the sound of it. */
        private const val STARTED = "\u0622\u063a\u0627\u0632"

        /** «بلندی» — the actionable half, since a muted handset reports the same outcome. */
        private const val VOLUME_WORD = "\u0628\u0644\u0646\u062f\u06cc"

        /** «شنیده شد» — the claim no code path here may make; only an ear can. */
        private const val HEARD_CLAIM = "\u0634\u0646\u06cc\u062f\u0647 \u0634\u062f"

        private const val MAX_BANNER_LENGTH = 180
    }
}
