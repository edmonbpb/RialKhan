package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.network.SpeechResult
import com.rialkhan.app.util.CloudVoiceAudio
import com.rialkhan.app.util.CloudVoiceFailure
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one bridge between what Google answered and what the scan card is allowed to say
 * (`cloudVoiceAudioOf`, `MainViewModel.kt:1734`).
 *
 * The Kotlin compiler guarantees this `when` covers every `SpeechResult`, so it cannot silently drop
 * a case — but it has no opinion at all about WHICH case went to WHICH arrow. Swapping
 * `Blocked -> NoConnection` with `Unreachable -> SanctionBlocked` compiles clean and then tells the
 * person holding the phone that their internet is dead when the route was blocked at the border,
 * which is the exact accusation register rows B-45 and B-62 were filed to stop. Every case here pins
 * one arrow.
 */
class CloudVoiceMappingTest {

    private val take = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)

    private fun refused(result: SpeechResult): CloudVoiceFailure {
        val audio = cloudVoiceAudioOf(result)
        assertTrue("expected a refusal for $result, got $audio", audio is CloudVoiceAudio.Refused)
        return (audio as CloudVoiceAudio.Refused).failure
    }

    @Test
    fun playableBytesTravelToThePlayerUnchanged() {
        val audio = cloudVoiceAudioOf(SpeechResult.Ready(take, "audio/wav"))
        assertTrue("expected Ready, got $audio", audio is CloudVoiceAudio.Ready)
        assertArrayEquals(take, (audio as CloudVoiceAudio.Ready).wav)
    }

    @Test
    fun aMissingKeyIsNamedAsAKeyProblemAndNotAsANetworkProblem() {
        assertEquals(CloudVoiceFailure.NoApiKey, refused(SpeechResult.NoKey))
    }

    @Test
    fun aBlockedRouteAndADeadConnectionAreNeverTheSameClaim() {
        val blocked = refused(SpeechResult.Blocked)
        val unreachable = refused(SpeechResult.Unreachable)
        assertEquals(CloudVoiceFailure.SanctionBlocked, blocked)
        assertEquals(CloudVoiceFailure.NoConnection, unreachable)
        assertNotEquals(
            "a border block must not be reported as a dead internet (docs/ISSUES.md B-45)",
            blocked,
            unreachable,
        )
    }

    @Test
    fun googleRefusingAndGoogleAnsweringWithNothingPlayableAreDifferentFacts() {
        assertEquals(CloudVoiceFailure.Rejected, refused(SpeechResult.Rejected(code = 400, detail = "bad request")))
        assertEquals(CloudVoiceFailure.NoAudio, refused(SpeechResult.NoAudio))
        assertNotEquals(refused(SpeechResult.NoAudio), refused(SpeechResult.Rejected(403, "denied")))
    }

    @Test
    fun everyRefusalKindKeepsItsOwnName() {
        val refusals = listOf(
            SpeechResult.NoKey,
            SpeechResult.Blocked,
            SpeechResult.Unreachable,
            SpeechResult.Rejected(500, "server"),
            SpeechResult.NoAudio,
        )
        val mapped = refusals.map { refused(it) }
        assertEquals(
            "five different answers from Google must not collapse into fewer than five reasons",
            CloudVoiceFailure.entries.size,
            mapped.toSet().size,
        )
        assertEquals(mapped.toSet().size, mapped.distinct().size)
    }

    @Test
    fun aRefusalNeverPretendsToCarryAudio() {
        val refusals = listOf(
            SpeechResult.NoKey,
            SpeechResult.Blocked,
            SpeechResult.Unreachable,
            SpeechResult.Rejected(429, "quota"),
            SpeechResult.NoAudio,
        )
        for (result in refusals) {
            assertTrue(
                "$result must not reach the player as playable audio",
                cloudVoiceAudioOf(result) !is CloudVoiceAudio.Ready,
            )
        }
    }
}
