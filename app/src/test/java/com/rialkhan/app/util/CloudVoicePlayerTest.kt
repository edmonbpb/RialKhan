package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure decisions behind the cloud reading (contract
 * `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md` §3).
 *
 * The defect this class exists for is measured, not hypothetical: on the owner's SM-A155F the press of
 * the read-aloud control produced no speech, no log line and no audio player, because the old path
 * returned before touching an engine the handset had never given a Persian voice — and the card said
 * nothing. So every rule here is about what the app is allowed to CLAIM after an attempt, and the
 * claims are checked against values, never against source text.
 *
 * Deliberate breaks, and which case reddens:
 *  1. drop the `throwable` arm of `voiceReadingOutcomeOf` ->
 *     [aThrowOutranksEveryOtherSignalOnTheWayToAnOutcome];
 *  2. send `throwable.toString()` instead of the class name in `VoiceReadingOutcome.failedWith` ->
 *     [failedWithNamesTheThrowableClassAndNeverItsMessage];
 *  3. fold every `CloudVoiceFailure` into one generic outcome ->
 *     [everyCloudFailureReasonKeepsItsOwnOutcomeName];
 *  4. let an empty payload fall through to `Played` ->
 *     [anEmptyPayloadIsNeverReportedAsAPlayedReading];
 *  5. make `cloudVoiceIsSpeakingAt` true for `Finished` too ->
 *     [onlyTheStartedStageLeavesAReadingInProgress];
 *  6. make `cloudVoiceDeletesFileAt` true only for `Finished` ->
 *     [everyEndStageDeletesTheCachedFile];
 *  7. name the cache file after the sentence instead of the bytes ->
 *     [theCacheFileNameIsDerivedFromThePayloadAlone].
 */
class CloudVoicePlayerTest {

    // ---- voiceReadingOutcomeOf: the one rule that names an attempt ------------------------------

    @Test
    fun aThrowOutranksEveryOtherSignalOnTheWayToAnOutcome() {
        val outcome = voiceReadingOutcomeOf(
            payloadBytes = 4096,
            failure = CloudVoiceFailure.NoApiKey,
            playerError = "error_mediaserver",
            throwable = IllegalStateException("route died"),
        )
        assertEquals(VoiceReadingOutcome.Failed("IllegalStateException"), outcome)
    }

    @Test
    fun failedWithNamesTheThrowableClassAndNeverItsMessage() {
        val leaky = IllegalStateException("AIzaSECRETKEY1234567890 /data/data/com.rialkhan.app")
        val outcome = VoiceReadingOutcome.failedWith(leaky)
        assertEquals("IllegalStateException", outcome.label)
        assertFalse("a throwable message must not reach the card", outcome.label.contains("AIza"))
        assertFalse("a filesystem path must not reach the card", outcome.label.contains("/data/"))
    }

    @Test
    fun aPlayerErrorOutranksTheReasonTheCallerSupplied() {
        val outcome = voiceReadingOutcomeOf(
            payloadBytes = 2048,
            failure = CloudVoiceFailure.NoConnection,
            playerError = "error_decoder",
        )
        assertEquals(VoiceReadingOutcome.Failed("error_decoder"), outcome)
    }

    @Test
    fun aReasonFromTheCloudBecomesBlockedAndNotAFailure() {
        val outcome = voiceReadingOutcomeOf(payloadBytes = 0, failure = CloudVoiceFailure.SanctionBlocked)
        assertEquals(VoiceReadingOutcome.Blocked(CloudVoiceFailure.SanctionBlocked), outcome)
    }

    @Test
    fun anEmptyPayloadIsNeverReportedAsAPlayedReading() {
        assertEquals(VoiceReadingOutcome.EmptyAudio, voiceReadingOutcomeOf(payloadBytes = 0))
        assertEquals(VoiceReadingOutcome.EmptyAudio, voiceReadingOutcomeOf(payloadBytes = -1))
    }

    @Test
    fun aReadingThatNeverHappenedNeverClaimsToHavePlayed() {
        val neverHappened = listOf(
            voiceReadingOutcomeOf(payloadBytes = 0),
            voiceReadingOutcomeOf(payloadBytes = 512, failure = CloudVoiceFailure.NoApiKey),
            voiceReadingOutcomeOf(payloadBytes = 512, failure = CloudVoiceFailure.Rejected),
            voiceReadingOutcomeOf(payloadBytes = 512, playerError = "error_bad_sampling_rate"),
            voiceReadingOutcomeOf(payloadBytes = 512, throwable = IllegalArgumentException("x")),
        )
        for (outcome in neverHappened) {
            assertNotEquals(
                "an attempt that did not speak must not be reported as spoken: $outcome",
                VoiceReadingOutcome.Played,
                outcome,
            )
        }
        assertEquals(
            "and a real hand-off to the player must still be able to say Played",
            VoiceReadingOutcome.Played,
            voiceReadingOutcomeOf(payloadBytes = 512),
        )
    }

    @Test
    fun everyCloudFailureReasonKeepsItsOwnOutcomeName() {
        val outcomes = CloudVoiceFailure.entries.map { voiceReadingOutcomeOf(payloadBytes = 0, failure = it) }
        assertEquals(CloudVoiceFailure.entries.size, outcomes.toSet().size)
        for ((failure, outcome) in CloudVoiceFailure.entries.zip(outcomes)) {
            assertEquals(VoiceReadingOutcome.Blocked(failure), outcome)
        }
    }

    // ---- stage rules: is-speaking, and the delete-on-failure promise -----------------------------

    @Test
    fun onlyTheStartedStageLeavesAReadingInProgress() {
        for (stage in CloudVoiceStage.entries) {
            assertEquals(
                "is-speaking at $stage",
                stage == CloudVoiceStage.Started,
                cloudVoiceIsSpeakingAt(stage),
            )
        }
    }

    @Test
    fun everyEndStageDeletesTheCachedFile() {
        assertFalse(cloudVoiceIsSpeakingAt(CloudVoiceStage.Failed))
        for (stage in CloudVoiceStage.entries) {
            assertEquals(
                "file kept at $stage",
                stage == CloudVoiceStage.Started,
                !cloudVoiceDeletesFileAt(stage),
            )
        }
        assertTrue("a playback that threw must not leave its bytes in cacheDir",
            cloudVoiceDeletesFileAt(CloudVoiceStage.Failed))
        assertTrue("a playback the user stopped must not leave its bytes behind",
            cloudVoiceDeletesFileAt(CloudVoiceStage.Stopped))
    }

    // ---- cache file naming -----------------------------------------------------------------------

    @Test
    fun theSameBytesAlwaysLandOnTheSameFileName() {
        val take = ByteArray(64) { (it % 17).toByte() }
        assertEquals(cloudVoiceFileNameOf(take), cloudVoiceFileNameOf(take.copyOf()))
    }

    @Test
    fun differentPayloadsOfTheSameLengthNeverShareAFileName() {
        val a = ByteArray(64) { 1 }
        val b = ByteArray(64) { 2 }
        assertEquals(a.size, b.size)
        assertNotEquals(cloudVoiceFileNameOf(a), cloudVoiceFileNameOf(b))
    }

    @Test
    fun theCacheFileNameIsDerivedFromThePayloadAlone() {
        val take = byteArrayOf(9, 8, 7, 6, 5)
        val name = cloudVoiceFileNameOf(take)
        assertTrue("name must carry the prefix: $name", name.startsWith(CloudVoiceFilePrefix))
        assertTrue("name must be a .wav: $name", name.endsWith(CloudVoiceFileSuffix))
        val middle = name.removePrefix(CloudVoiceFilePrefix).removeSuffix(CloudVoiceFileSuffix)
        assertTrue("name must state the byte length: $middle", middle.startsWith("${take.size}-"))
        val digest = middle.substringAfter('-')
        assertEquals("a 64-bit fingerprint is 16 hex characters", 16, digest.length)
        assertTrue("fingerprint is hex: $digest", digest.all { it in "0123456789abcdef" })
    }

    @Test
    fun anEmptyPayloadStillGetsAUsableNameAndIsNotConfusedWithAnotherEmptyPayload() {
        val name = cloudVoiceFileNameOf(ByteArray(0))
        assertTrue(name.startsWith(CloudVoiceFilePrefix))
        assertTrue("the zero-length case must state length 0, not omit it: $name",
            name.contains("-0-") || name.removePrefix(CloudVoiceFilePrefix).startsWith("0-"))
    }
}
