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
