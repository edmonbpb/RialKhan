package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.auth.SyncOutcome
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-36, the behavioural half of it — the one the register says was still owed.
 *
 * [DriveSendBusyStateTest.aThrowFromTheEngineStillGivesTheCardBack] reads the source of the push
 * and looks for the words "try {" and "SyncOutcome.Failed". That stays green when the code is
 * never executed, so it cannot tell the fixed engine from the unfixed one. These tests CALL
 * [backupOutcomeOf], the function `runBackup` now goes through, and look at what comes back.
 *
 * No Persian is typed here: the sentence is built by the production code, so a reworded promise
 * cannot hide behind a copy a test keeps agreeing with itself.
 */
class BackupOutcomeTest {

    @Test
    fun aStepThatAnswersKeepsItsOwnAnswer() = runTest {
        val answered = SyncOutcome.CloudPushed("backup.json", 2_048L, 7, 3, 0)

        val outcome = backupOutcomeOf { answered }

        assertSame("a step that answered must reach the banner unchanged", answered, outcome)
    }

    /** The defect itself: the engine threw, so the push must still end with something to say. */
    @Test
    fun aThrownEngineStepBecomesAFailedOutcomeWithAReadableReason() = runTest {
        val outcome = backupOutcomeOf { throw IllegalStateException("the engine refused to run") }

        assertTrue("a throwing engine must produce Failed, got $outcome", outcome is SyncOutcome.Failed)
        val reason = (outcome as SyncOutcome.Failed).reasonFa
        assertFalse(
            "a Failed outcome with no reason is the dead spinner this row was filed for",
            reason.isBlank(),
        )
        assertTrue(
            "the reason has to be the Persian sentence, not the exception text: $reason",
            reason.any { it.code in ARABIC_BLOCK_BEGIN..ARABIC_BLOCK_END },
        )
    }

    /**
     * The ordinary case of the same defect: a socket that died, which is an [IOException] and so not
     * a [RuntimeException] at all. This pins that the seam catches [Exception] rather than "whatever
     * is unchecked" — narrowing the catch would leave the card stuck on a dropped connection, which
     * is one of the ways this row was found.
     */
    @Test
    fun aCheckedIoExceptionIsCaughtToo() = runTest {
        val outcome = backupOutcomeOf { throw IOException("the connection died") }

        assertTrue("a dead connection must produce Failed, got $outcome", outcome is SyncOutcome.Failed)
        assertFalse(
            "an IOException the user can do nothing about still has to be said on the card",
            (outcome as SyncOutcome.Failed).reasonFa.isBlank(),
        )
    }

    /**
     * The one throw the seam must NOT swallow. A cancelled coroutine is being torn down, and a
     * Failed here would publish a banner for work nobody pressed; the exception has to keep
     * unwinding so the scope's own cleanup still runs.
     *
     * `kotlin-test` is not on this module's test classpath, so JUnit's `assertThrows` plays the
     * part `assertFailsWith` would: the assertion is the same one — that the throw ESCAPES.
     */
    @Test
    fun aCancellationStillEscapesTheSeam() = runTest {
        val thrown = assertThrows(CancellationException::class.java) {
            runBlocking { backupOutcomeOf { throw CancellationException("the caller was torn down") } }
        }

        assertEquals(
            "the cancellation must reach the caller, not the banner",
            "the caller was torn down",
            thrown.message,
        )
    }

    /**
     * A throw is a transport fault, never Google's 401/403, so it must not be marked
     * `tokenRejected`: that flag is the only thing the T-38 branch in `runBackup` watches, and a
     * plain engine crash must not revoke the person's grants.
     */
    @Test
    fun aThrownEngineStepIsNotMarkedAsARejectedToken() = runTest {
        val outcome = backupOutcomeOf { throw IllegalStateException("the engine refused to run") }

        assertFalse(
            "revoking grants over a crash is not what the 403 reset is for",
            (outcome as SyncOutcome.Failed).tokenRejected,
        )
    }


    /**
     * The catch must stay `Exception`. An `Error` is a fatal JVM condition, not a backup that failed,
     * and widening the arm back to `Throwable` would swallow it into a Persian banner with nothing in
     * the log to say a process died - the exact un-pinned widening this register row was filed for.
     *
     * Without this case all five siblings stayed green under that mutation, which the read-only review
     * checked by widening the catch itself.
     */
    @Test
    fun anErrorIsNotSwallowedByTheSeam() {
        val thrown = assertThrows(StackOverflowError::class.java) {
            runBlocking { backupOutcomeOf { throw StackOverflowError("the stack gave out") } }
        }

        assertEquals("the stack gave out", thrown.message)
    }

    /**
     * The reason has to carry the engine's own words. A Persian sentence with the cause deleted still
     * reads "the backup did not happen" and tells the person nothing they cannot already see; the
     * reviewer measured that dropping the interpolation leaves every case green.
     */
    @Test
    fun theReasonCarriesTheEngineMessage() = runTest {
        val outcome = backupOutcomeOf { throw IllegalStateException("the engine refused to run") }

        assertTrue(
            "the cause has to survive into the banner, got: ${(outcome as SyncOutcome.Failed).reasonFa}",
            outcome.reasonFa.contains("the engine refused to run"),
        )
    }

    private companion object {
        /** The Arabic block, where Persian letters live; named by codepoint so nothing is pasted. */
        const val ARABIC_BLOCK_BEGIN = 0x0600
        const val ARABIC_BLOCK_END = 0x06FF
    }
}
