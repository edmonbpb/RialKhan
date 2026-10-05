package com.rialkhan.app.ui.screens

import com.rialkhan.app.util.LiveVoicePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-20 / T-23 — the two decisions the assistant screen makes outside Compose.
 *
 * Both defects were "the screen knows the state but never acts on it": the error banner kept a
 * dismiss callback that dismissed nothing, and the microphone session had no end. These hold the
 * answers apart from the renderer so a regression fails here instead of on a device.
 */
class AssistantScreenDecisionsTest {

    // ================================================================
    // T-20 — what the error banner is allowed to show.
    //
    // «بستن» now clears the error where it lives (`MainViewModel.dismissChatError`), so the only rule
    // left on the screen is the one it genuinely owns: a failure that is already being retried must
    // not shout over the retry, and must come back if the retry does not clear it.
    // ================================================================
    @Test
    fun noComplaintMeansNoBanner() {
        assertNull(chatErrorToShow(currentError = null, isSending = false))
    }

    @Test
    fun anUnaddressedFailureIsShownInItsOwnWords() {
        assertEquals(
            "the model refused",
            chatErrorToShow(currentError = "the model refused", isSending = false),
        )
    }

    @Test
    fun aRequestInFlightSilencesTheOlderFailureOnlyWhileItRuns() {
        val whileInFlight = chatErrorToShow(currentError = "the model refused", isSending = true)
        val afterTheRetry = chatErrorToShow(currentError = "the model refused", isSending = false)

        assertNull(whileInFlight)
        assertEquals("the model refused", afterTheRetry)
    }

    @Test
    fun aDifferentFailureReachesTheUserOnItsOwn() {
        assertEquals(
            "quota exceeded",
            chatErrorToShow(currentError = "quota exceeded", isSending = false),
        )
    }

    // ================================================================
    // T-31 — what the bubble is allowed to show for a stored reply.
    // The fixtures are built from escapes so a mangled codepoint cannot quietly change the claim.
    // ================================================================
    @Test
    fun numericNewlinesBecomeRealLineBreaks() {
        val modelSaid = "first&#10;&#10;second"
        assertEquals("first\n\nsecond", assistantDisplayText(modelSaid))
    }

    @Test
    fun markdownEmphasisMarkersAreDroppedAndTheWordsStay() {
        val modelSaid = "**14,850,000** \u0631\u06CC\u0627\u0644"
        assertEquals("14,850,000 \u0631\u06CC\u0627\u0644", assistantDisplayText(modelSaid))
    }

    @Test
    fun everyDigitAndSeparatorSurvivesTheCleanup() {
        // The whole point of the defect was readability; a function that changed a figure while
        // prettifying the reply would be worse than the literal `&#10;` it removes.
        val money = "\u06F1,\u06F4\u06F8\u06F5\u060C\u06F0\u06F0\u06F0"
        val modelSaid = "&#10;**" + money + "**&#10;"
        val cleaned = assistantDisplayText(modelSaid)
        assertTrue("money must pass through untouched: $cleaned", cleaned.contains(money))
        assertFalse(cleaned.contains('*'))
        assertFalse(cleaned.contains("&#10;"))
    }

    @Test
    fun ampersandEntitiesAreDecodedLastSoAmpersandLtStaysLiteral() {
        assertEquals("<b>", assistantDisplayText("&lt;b&gt;"))
        assertEquals("&lt;b&gt;", assistantDisplayText("&amp;lt;b&amp;gt;"))
    }

    @Test
    fun plainTextIsReturnedByteForByte() {
        val plain = "\u0628\u0627 \u06A9\u0645\u0627\u0644 \u0645\u06CC\u0644"
        assertEquals(plain, assistantDisplayText(plain))
    }

    // ================================================================
    // T-23 — which phases still own the microphone.
    // ================================================================
    @Test
    fun onlyIdleLeavesTheMicrophoneAlone() {
        assertFalse(microphoneIsOpen(LiveVoicePhase.IDLE))
        assertTrue(microphoneIsOpen(LiveVoicePhase.LISTENING))
    }

    @Test
    fun thinkingAndSpeakingStillNeedAnOffSwitch() {
        // The recognizer is quiet in these two phases while `scheduleTurn` has already promised it
        // the next turn, so reading them as "not listening" is how a session outlived its screen.
        for (phase in listOf(LiveVoicePhase.THINKING, LiveVoicePhase.SPEAKING)) {
            assertTrue("$phase still holds the microphone", microphoneIsOpen(phase))
        }
    }
}
