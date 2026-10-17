package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.auth.AUTHORIZE_TIMED_OUT_FA
import com.rialkhan.app.auth.GoogleDriveTokenSource
import com.rialkhan.app.auth.StubDriveTokenSource
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.util.AccessState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-31 — a Drive send has to say it is running, and has to stop saying it when it stops.
 *
 * Measured on the owner's SM-A155F (`docs/reports/raw/b31-05-banner-timeline.txt`): a real press put
 * its banner on the screen about 35 s later, and a second press had nothing on screen 4 m 22 s later.
 * The banner is not the defect — the gap between the press and the banner is, and it was empty
 * because `isBackupBusy` was raised only inside `runBackup`, i.e. after the token had answered, while
 * the token question alone is bounded by [GoogleDriveTokenSource.AUTHORIZE_WAIT_MS].
 *
 * `driveSendStateFor` is the rule that closes it, and these tests ask the register's three questions
 * of it: is a press visible before the token answers, does every branch that ends the send give the
 * buttons back, and does a token phase without a token leave a reason to read. The first and the last
 * are also asked of the production source itself: a value assertion reads the state the flag ended
 * up in, not the sequence of writes that produced it. A collector on a `combine` of the two flows
 * could tell the orders apart — the wrong one publishes `busy=false` while the outcome is still
 * null — so the source check is a deliberate choice, not a proof that no value test could have seen
 * the order. The instrument is the one
 * `PersianGroupingSeparatorTest.noDisplaySourceRestatesTheGroupingRule` already uses here.
 *
 * No Persian is typed in this file: the sentences are the ones the production code declares, imported
 * by name, so a reworded promise cannot be hidden behind a copy a test keeps agreeing with itself.
 */
class DriveSendBusyStateTest {

    /** The phases that keep the send running: the press, and the push the press handed off to. */
    private val holdingPhases = listOf(DriveSendPhase.Pressed, DriveSendPhase.TokenReady)

    /** The four branches a token answer can end the send with. */
    private val endingPhases = listOf(
        DriveSendPhase.ConsentOffered,
        DriveSendPhase.ConsentExhausted,
        DriveSendPhase.TokenRefused(AUTHORIZE_TIMED_OUT_FA),
        DriveSendPhase.NoSession,
    )

    private val allPhases = holdingPhases + endingPhases

    @Test
    fun aPressIsBusyAndClaimsNoResultYet() {
        val state = driveSendStateFor(DriveSendPhase.Pressed)

        assertTrue("the button the user just pressed must show the send running", state.busy)
        assertNull("a press is not a result; printing one would be the old lie", state.outcome)
    }

    /**
     * `Ready` does not release: it hands the send to `runBackup`, which is the branch that uploads.
     * Releasing here would stop the spinner in the middle of the push — the same emptiness this row
     * was filed for, a token answer later. `thePushThatTookTheFlagGivesItBackAfterItsResult`
     * pins the other half: the flag the hand-off keeps is lowered once the result exists.
     */
    @Test
    fun aTokenInHandStaysBusyBecauseThePushIsTheWork() {
        val state = driveSendStateFor(DriveSendPhase.TokenReady)

        assertTrue("the push is what the user waited for; it may not look finished", state.busy)
        assertNull(state.outcome)
    }

    @Test
    fun everyTokenBranchThatEndsTheSendGivesTheButtonsBack() {
        endingPhases.forEach { phase ->
            assertFalse("$phase ends the send and must not leave the card disabled", driveSendStateFor(phase).busy)
        }
    }

    /**
     * The half that makes the release matter: while `busy` is true `BackupButton` disables all four
     * rows of the backup card, so an ending phase that keeps the flag leaves the card dead until the
     * app restarts — a longer and quieter failure than the silence B-31 was filed for.
     */
    @Test
    fun onlyThePressAndThePushHoldTheCardClosed() {
        val holding = allPhases.filter { driveSendStateFor(it).busy }

        assertEquals("expected exactly the press and the push to keep the buttons closed, got $holding",
            listOf(DriveSendPhase.Pressed, DriveSendPhase.TokenReady), holding)
    }

    @Test
    fun noTokenPhaseThatEndsWithoutATokenIsSwallowed() {
        endingPhases.forEach { phase ->
            val outcome = driveSendStateFor(phase).outcome
            assertNotNull("$phase ended the token phase, so it has to be said on the card", outcome)
            val reason = reasonFaOf(outcome!!)
            assertFalse("$phase would print an empty banner", reason.isBlank())
            assertTrue("the reason has to be the Persian sentence, not an exception string: $reason",
                reason.any { it.code in ARABIC_BLOCK_BEGIN..ARABIC_BLOCK_END })
        }
    }

    /** Each ending phase carries the sentence the ViewModel declares for it, byte for byte. */
    @Test
    fun eachEndingPhaseCarriesItsOwnDeclaredSentence() {
        assertEquals(DRIVE_CONSENT_ASKED_FA, reasonFaOf(driveSendStateFor(DriveSendPhase.ConsentOffered).outcome))
        assertEquals(DRIVE_CONSENT_DECLINED_FA, reasonFaOf(driveSendStateFor(DriveSendPhase.ConsentExhausted).outcome))
        assertEquals(DRIVE_NO_SESSION_FA, reasonFaOf(driveSendStateFor(DriveSendPhase.NoSession).outcome))
    }

    /**
     * The register's third question. The timeout is the answer the token source gives when the
     * provider never replies ([GoogleDriveTokenSource.request] turns
     * `withTimeoutOrNull(AUTHORIZE_WAIT_MS)` into this very literal), and it has to reach the screen
     * as a reason rather than as the end of the coroutine.
     *
     * The bound is checked two ways: the sentence must quote the wait in the digits the app displays —
     * a message naming 25 s while the code waits 60 s is the stale-promise shape this register keeps
     * filing — and the refusal must NOT be marked `tokenRejected`, because Drive was never reached and
     * the 403 reset that flag drives would revoke grants over a timeout.
     */
    @Test
    fun aTokenPhaseThatTimesOutLeavesAReasonAnyoneCanRead() {
        val state = driveSendStateFor(DriveSendPhase.TokenRefused(AUTHORIZE_TIMED_OUT_FA))

        assertFalse("a timeout ends the send", state.busy)
        val failure = state.outcome
        assertTrue("a refused token phase is a failure the card shows in red, got $failure",
            failure is SyncOutcome.Failed)
        assertEquals(AUTHORIZE_TIMED_OUT_FA, (failure as SyncOutcome.Failed).reasonFa)
        assertFalse("no Drive answer was seen, so this is not the 403 that revokes grants", failure.tokenRejected)

        val seconds = PersianNumberUtil.toPersianDigits(
            (GoogleDriveTokenSource.AUTHORIZE_WAIT_MS / 1_000L).toString(),
        )
        assertTrue("the timeout sentence must name the wait it names ($seconds): $AUTHORIZE_TIMED_OUT_FA",
            AUTHORIZE_TIMED_OUT_FA.contains(seconds))
    }

    @Test
    fun thePushThatTookTheFlagGivesItBackAfterItsResult() {
        val runBackup = bodyOf("fun runBackup(")

        val published = runBackup.indexOf("_backupOutcome.value = outcome")
        val released = runBackup.indexOf("_isBackupBusy.value = false")
        assertTrue("the flag goes up at the start of the push", runBackup.contains("_isBackupBusy.value = true"))
        assertTrue("no result publish or no release in the push, so it never gives the card back",
            published >= 0 && released >= 0)
        assertTrue("the flag drops before the result is published, so the card flashes empty",
            released > published)
    }

    /**
     * B-31 in one line: the press must be published before the token is asked for. Moving the publish
     * below `source.request(` reproduces the measured defect exactly, and setting the flag by hand
     * here instead of through `driveSendStateFor` puts a second, unpinned busy rule in the same path.
     */
    @Test
    fun thePressIsPublishedBeforeTheTokenIsAskedFor() {
        val push = bodyOf("fun pushBackupToDrive(")

        val pressed = push.indexOf("publishDriveSend(DriveSendPhase.Pressed)")
        val asksForToken = push.indexOf("source.request(")
        assertTrue("the press is not published, so nothing on screen says it is running", pressed >= 0)
        assertTrue("the token ask is not readable in the source, so this test would judge nothing", asksForToken >= 0)
        assertTrue("the token is awaited first, so the press itself stays invisible", pressed < asksForToken)
        assertFalse("busy is written outside driveSendStateFor, so no phase rule covers the press",
            push.contains("_isBackupBusy.value"))
    }

    /**
     * B-36 — if the engine throws (a socket dies, Gson returns the wrong shape, a file read fails),
     * the card must still recover: the flag drops, a Failed outcome is published, and the next press
     * starts clean. A `combine` collector would separate the two orders  the wrong one publishes
     * `busy=false` with a null outcome  so a value test could have done this; it stays a source
     * check because ORDER is what the row is about, and it now follows the rule to where the rule
     * lives:
     *  - [backupOutcomeOf] calls the engine inside a `try` and turns a throw into
     *    `SyncOutcome.Failed`, so the card has a reason to show;
     *  - `runBackup` takes its outcome from that seam and lowers the flag AFTER the call, so the
     *    release runs whether the engine answered normally or threw.
     *
     * What the rule actually does when it runs is executed, not read, by `BackupOutcomeTest`.
     */
    @Test
    fun aThrowFromTheEngineStillGivesTheCardBack() {
        val seam = bodyOf("fun backupOutcomeOf(")

        // The engine call must be inside a try
        assertTrue(
            "the engine call is not wrapped, so a throw escapes and the flag stays up forever",
            seam.contains("try {") || seam.contains("try{"),
        )
        val actionIdx = seam.indexOf("action()")
        val tryIdx = seam.lastIndexOf("try", actionIdx)
        assertTrue(
            "action() is not inside a try block",
            actionIdx >= 0 && tryIdx >= 0 && tryIdx < actionIdx,
        )

        // The catch must produce a Failed outcome so the card shows a reason
        val catchIdx = seam.indexOf("catch", actionIdx)
        assertTrue(
            "no catch after action(), so a throw is unhandled",
            catchIdx >= 0,
        )
        val failedInCatch = seam.substring(catchIdx).indexOf("SyncOutcome.Failed")
        assertTrue(
            "the catch does not produce a SyncOutcome.Failed, so the card would show nothing",
            failedInCatch >= 0,
        )

        // The flag release must follow the call that produces the outcome, so it runs whether the
        // engine answered normally or threw.
        val runBackup = bodyOf("fun runBackup(")
        val asked = runBackup.indexOf("backupOutcomeOf(action)")
        val released = runBackup.indexOf("_isBackupBusy.value = false")
        assertTrue("the push no longer goes through the seam, so nothing catches its throw", asked >= 0)
        assertTrue("the flag release is missing", released >= 0)
        assertTrue(
            "the flag is lowered before the engine is asked, so the card flashes open mid-push",
            released > asked,
        )
    }

    /**
     * The stored record and the live session may never disagree about the same moment.
     *
     * `MainViewModel.signOutOfGoogle` drops the stored record synchronously and launches the real
     * Google sign-out behind it, so the window is on every sign-out: [StubDriveTokenSource] still holds
     * a `currentUser.email` while the app has already let the account go, and the card said a Google
     * session was open beside a send row that refuses to move. [driveAccountNameFor] asks the record
     * first, which is the whole rule, and this drives the two facts that actually disagree with no
     * device, no ViewModel and no Robolectric.
     *
     * What protects the Drive rows here is no longer a gate — the gate was deleted on 2026-10-17, see
     * `docs/reports/raw/no-login-gate-contract-2026-10-17.md`. It is `AccessState.isLoggedIn` alone, so
     * an address sitting on record without a flag behind it must still name nobody (the old guest/lock
     * arms of this case are repointed onto that, not dropped). The last three arms keep the first two
     * from passing by accident: a session still answers the live address, and a session whose source
     * answers nothing is not an address, so a null here means the record or the session was asked - not
     * that the rule was emptied.
     */
    @Test
    fun aSessionWithNoRecordNamesNoDriveAccountWhileTheLiveOneStillHoldsOne() {
        val session = StubDriveTokenSource("firebase.session@gmail.com", "ya29.a0AfB_byC")
        val live = session.currentAccountName

        for (state in listOf(
            AccessState(),
            AccessState(accountEmail = "left-over@example.com"),
        )) {
            assertNull(
                "the record says isLoggedIn=false (address on record: \"${state.accountEmail}\"), so the " +
                    "card may not name $live",
                driveAccountNameFor(state, live),
            )
        }

        assertEquals(
            "a signed-in record must show the session's own address, not the one the record remembers",
            "firebase.session@gmail.com",
            driveAccountNameFor(AccessState().asSignedIn("owner@example.com"), live),
        )
        assertNull(
            "a record with no live address behind it names nobody: the card would promise a folder the " +
                "session cannot prove",
            driveAccountNameFor(AccessState().asSignedIn("owner@example.com"), null),
        )
        assertNull(
            "a blank live address is not an address to print",
            driveAccountNameFor(AccessState().asSignedIn("owner@example.com"), "   "),
        )
    }

    private fun reasonFaOf(outcome: SyncOutcome?): String = when (outcome) {
        is SyncOutcome.Failed -> outcome.reasonFa
        is SyncOutcome.Skipped -> outcome.reasonFa
        else -> error("a Drive send that ended must publish Failed or Skipped, got $outcome")
    }

    /**
     * The body of one function of the production ViewModel, comment lines dropped and braces matched.
     * The sources are a tree inside the module, so this reads them from disk; nothing here runs
     * Android, Robolectric or a device.
     */
    private fun bodyOf(signature: String): String {
        val code = mainViewModelSource().readText()
        val start = code.indexOf(signature)
        assertTrue("no $signature in the file this test reads", start >= 0)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    private fun mainViewModelSource(): File {
        val fromModule = File("src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no MainViewModel.kt under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }

    private companion object {
        /** The Arabic block, where Persian letters live; named by codepoint so nothing is pasted. */
        const val ARABIC_BLOCK_BEGIN = 0x0600
        const val ARABIC_BLOCK_END = 0x06FF
    }
}
