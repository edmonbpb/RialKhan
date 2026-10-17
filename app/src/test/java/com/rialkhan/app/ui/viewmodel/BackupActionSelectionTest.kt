package com.rialkhan.app.ui.viewmodel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract item 2 — only the pressed backup row spins. Two things have to hold, and each gets its own
 * check: the *rule* for which row is running, and the *production write* that uses it.
 *
 * The rule is `BackupAction.DriveSend.takeIf { state.busy }`, whose `state` is [driveSendStateFor]
 * (Android-free), so [aRunningDriveSendNamesDriveSendAndAFinishedOneNamesNothing] pins it with values
 * and no device. On its own that test would stay green if the production code stopped calling the
 * rule, so [theProductionWritesUseTheRuleTheValueTestPins] reads the two production lines and fails if
 * either drifts — the same source-read instrument the sibling `DriveSendBusyStateTest` uses.
 */
class BackupActionSelectionTest {

    private val holdingPhases = listOf(DriveSendPhase.Pressed, DriveSendPhase.TokenReady)

    private val endingPhases = listOf(
        DriveSendPhase.ConsentOffered,
        DriveSendPhase.ConsentExhausted,
        DriveSendPhase.TokenRefused("x"),
        DriveSendPhase.NoSession,
    )

    @Test
    fun aRunningDriveSendNamesDriveSendAndAFinishedOneNamesNothing() {
        holdingPhases.forEach { phase ->
            assertEquals(
                "$phase keeps the send running, so the pressed row is DriveSend",
                BackupAction.DriveSend,
                runningBackupFor(phase),
            )
        }
        endingPhases.forEach { phase ->
            assertNull("$phase ended the send, so no row may spin", runningBackupFor(phase))
        }
    }

    /**
     * What keeps the value test above from being a rule only the test holds: `publishDriveSend` must
     * select the action with the very `takeIf` the test mirrors, and `runBackup` must raise the pressed
     * action and clear it again. A production write that dropped the `takeIf` (leaving `DriveSend` up
     * after a finished send) or stopped clearing it would no longer contain these strings.
     */
    @Test
    fun theProductionWritesUseTheRuleTheValueTestPins() {
        val code = mainViewModelSource().readText()

        assertTrue(
            "publishDriveSend no longer selects DriveSend only while the send is busy; a finished " +
                "send would leave its row spinning",
            code.contains("_runningBackup.value = BackupAction.DriveSend.takeIf { state.busy }"),
        )
        assertTrue(
            "runBackup no longer raises the passed action, so the pressed row would never spin",
            code.contains("_runningBackup.value = action"),
        )
        assertTrue(
            "runBackup no longer clears the action, so a row would spin on after the send finished",
            code.contains("_runningBackup.value = null"),
        )
    }

    /** The exact expression `publishDriveSend` writes to `_runningBackup`. */
    private fun runningBackupFor(phase: DriveSendPhase): BackupAction? =
        BackupAction.DriveSend.takeIf { driveSendStateFor(phase).busy }

    /** The production source, tried from the module directory a test task runs in and from the repo root. */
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
}
