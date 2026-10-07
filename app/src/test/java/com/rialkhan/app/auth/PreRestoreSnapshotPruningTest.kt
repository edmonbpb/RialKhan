package com.rialkhan.app.auth

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JUnit over the keep-N rule for pre-restore snapshots — no Android, no Robolectric, no files.
 *
 * [snapshotsToPrune] is the only place a sealed copy of the user's financial history is ever chosen
 * for deletion, so the ways it could be wrong — reaping the newest copy, reaping the backup document,
 * ordering a name as text instead of as the millisecond it carries, deleting a file it cannot date —
 * are pinned here rather than found on a handset. [pruneStaleSnapshots] is the same rule against a
 * filesystem that fights back: it is what proves a cleanup can never break the restore beside it.
 */
class PreRestoreSnapshotPruningTest {

    private fun snapshot(millis: Long) = SNAPSHOT_PREFIX + millis + SNAPSHOT_SUFFIX

    private fun listingOf(vararg millis: Long) = millis.map { snapshot(it) }

    @Test
    fun theSnapshotNameRuleIsTheOneTheWriterUses() {
        assertEquals("pre_restore_", SNAPSHOT_PREFIX)
        assertEquals(".rkb", SNAPSHOT_SUFFIX)
        assertEquals(3, SNAPSHOT_KEEP)
        assertEquals("pre_restore_1791300074516.rkb", snapshot(1_791_300_074_516L))
    }

    @Test
    fun fiveSnapshotsUnderTheDefaultKeepReapTheTwoOldest() {
        assertEquals(
            listOf(snapshot(1L), snapshot(2L)),
            snapshotsToPrune(listingOf(1L, 2L, 3L, 4L, 5L)),
        )
    }

    @Test
    fun anUnsortedListingIsReapedByTheNameAndNotByItsPlaceInTheList() {
        val shuffled = listOf(snapshot(4_000L), snapshot(1_000L), snapshot(3_000L), snapshot(2_000L), snapshot(5_000L))

        assertEquals(
            listOf(snapshot(1_000L), snapshot(2_000L)),
            snapshotsToPrune(shuffled, keep = 3),
        )
    }

    @Test
    fun theMillisecondIsReadAsANumberNotAsAString() {
        // Sorted as text, `999999999999` comes last because it starts with a 9, and the pass would
        // reap `1000000000000` instead. Read as the milliseconds they claim to be, the twelve-digit
        // name is the older file.
        val twelveDigits = snapshot(999_999_999_999L)
        val thirteenDigits = snapshot(1_000_000_000_000L)
        val newest = snapshot(2_000_000_000_000L)

        val pruned = snapshotsToPrune(listOf(newest, twelveDigits, thirteenDigits), keep = 2)

        assertEquals(listOf(twelveDigits), pruned)
        assertTrue("the newest by name must survive: $pruned", newest !in pruned)
    }

    @Test
    fun theBackupDocumentAndEveryUnrelatedFileAreNeverCandidates() {
        val strangers = listOf(
            "rialkhan_backup.rkb",
            "rialkhan_key.rkk",
            "rialkhan_latest.json",
            "receipt_7.jpg",
            "pre_restore_readme.txt",
            "notes_pre_restore_9999999999999999999999.rkb",
        )

        val pruned = snapshotsToPrune(strangers + listingOf(1L, 2L, 3L, 4L, 5L))

        assertEquals(listOf(snapshot(1L), snapshot(2L)), pruned)
        strangers.forEach { assertFalse("a file this app did not name: $it", it in pruned) }
    }

    @Test
    fun aDirectoryAtOrBelowTheKeepRuleReapsNothing() {
        assertEquals(emptyList<String>(), snapshotsToPrune(emptyList()))
        assertEquals(emptyList<String>(), snapshotsToPrune(listingOf(1L)))
        assertEquals(emptyList<String>(), snapshotsToPrune(listingOf(1L, 2L)))
        assertEquals(emptyList<String>(), snapshotsToPrune(listingOf(1L, 2L, 3L)))
    }

    @Test
    fun aNameWhoseMillisecondCannotBeReadIsKeptNotDeleted() {
        val undatable = listOf(
            "pre_restore_.rkb",
            "pre_restore_abc.rkb",
            "pre_restore_1.5.rkb",
            "pre_restore_-1.rkb",
            "pre_restore_99999999999999999999999999999.rkb",
        )

        val pruned = snapshotsToPrune(undatable + listOf(snapshot(2_000L), snapshot(1_000L)), keep = 1)

        // Only the two dated names are candidates, so exactly the older of them may go; a file the
        // app cannot date is never a file the app deletes.
        assertEquals(listOf(snapshot(1_000L)), pruned)
        undatable.forEach { assertFalse("an undatable name stays: $it", it in pruned) }
    }

    @Test
    fun aNegativeKeepReapsNothingAndAZeroKeepReapsEveryDatedSnapshot() {
        val five = listingOf(1L, 2L, 3L, 4L, 5L)

        assertEquals(emptyList<String>(), snapshotsToPrune(five, keep = -1))
        assertEquals(five, snapshotsToPrune(five, keep = 0))
    }

    @Test
    fun everyRefusedDeleteStillLeavesTheNewestSnapshotsAlone() {
        val offered = mutableListOf<String>()
        val names = listingOf(1L, 2L, 3L, 4L, 5L)

        val leftovers = pruneStaleSnapshots(
            listNames = { names },
            deleteName = { name ->
                offered += name
                false
            },
            keep = 3,
        )

        assertEquals(listOf(snapshot(1L), snapshot(2L)), offered)
        assertEquals("a file that will not go is reported, not fatal", listOf(snapshot(1L), snapshot(2L)), leftovers)
        names.takeLast(3).forEach { assertFalse("the newest is never offered: $it", it in offered) }
    }

    @Test
    fun aListingThatRefusesToAnswerReapsNothingAndNeverRaises() {
        val offered = mutableListOf<String>()

        val leftovers = pruneStaleSnapshots(
            listNames = { throw IOException("the folder would not list") },
            deleteName = { name ->
                offered += name
                true
            },
        )

        assertEquals(emptyList<String>(), leftovers)
        assertEquals(emptyList<String>(), offered)
    }

    @Test
    fun aDeleteThatThrowsIsReportedAndDoesNotStopTheOnesAfterIt() {
        val offered = mutableListOf<String>()

        val leftovers = pruneStaleSnapshots(
            listNames = { listingOf(1L, 2L, 3L, 4L, 5L) },
            deleteName = { name ->
                offered += name
                if (name == snapshot(1L)) throw SecurityException("this name is not ours to remove")
                true
            },
        )

        assertEquals(listOf(snapshot(1L), snapshot(2L)), offered)
        assertEquals(listOf(snapshot(1L)), leftovers)
    }

    @Test
    fun theCopyJustWrittenSurvivesAClockTheUserMovedBackwards() {
        // Three snapshots already on the disk carry a later millisecond than the one being written
        // now, because the clock was moved forward for an earlier restore and back again. The name
        // rule alone therefore counts the fresh copy as the oldest thing in the folder.
        val justWritten = snapshot(1_000L)
        val everything = listOf(justWritten, snapshot(2_000L), snapshot(3_000L), snapshot(4_000L))

        val leftovers = pruneStaleSnapshots(
            listNames = { everything },
            deleteName = { false },
            keepName = justWritten,
            keep = 3,
        )

        assertEquals(
            "the name rule alone would have reaped the copy the outcome names",
            listOf(justWritten),
            snapshotsToPrune(everything, keep = 3),
        )
        assertEquals(emptyList<String>(), leftovers)
    }
}
