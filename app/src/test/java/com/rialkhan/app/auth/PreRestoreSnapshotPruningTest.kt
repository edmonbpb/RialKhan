package com.rialkhan.app.auth

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JUnit over what a restore writes down — no Android, no Robolectric, no device.
 *
 * [snapshotsToPrune] is the only place a sealed copy of the user's financial history is ever chosen
 * for deletion, so the ways it could be wrong — reaping the newest copy, reaping the backup document,
 * ordering a name as text instead of as the millisecond it carries, deleting a file it cannot date —
 * are pinned here rather than found on a handset. [pruneStaleSnapshots] is the same rule against a
 * filesystem that fights back: it is what proves a cleanup can never break the restore beside it.
 *
 * The last two cases below are the pictures a restore could not put back. [CloudBackupEngine.restore]
 * cannot be *called* from a plain JVM test — it wants a `Context`, a Room database and a socket, and
 * this host cannot fetch Robolectric's android-all jar at all — so the counting rule is pinned by
 * slicing the loop out of the engine's own source, comment lines dropped so no prose can satisfy it
 * and the two branches read apart so a counter outside the refused branch cannot stand in for it.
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

    // ---- the pictures a restore could not put back -------------------------------------------

    /**
     * A restore reports one number per picture it could not keep, and the settings screen reads that
     * number to choose between the success tone and the failure one. `ReceiptMediaStore.attach`
     * answers null on both of its refusal paths — the bytes never reached the disk, or the row was
     * refused — and the row that picture belonged to is already gone from the table by then, because
     * this same restore cleared it. A null that increments nothing is therefore a lost picture
     * wearing the tone of a finished restore.
     *
     * The count has to be a statement of the `else` branch itself, not a phrase found somewhere in
     * the loop: the branch is read on its own and the whole loop is counted too, so one line written
     * outside that branch cannot stand in for the refusal being counted.
     */
    @Test
    fun aRefusedPictureIsCountedMissingSoTheScreenCannotSayTheRestoreCompleted() {
        val loop = attachBranchesOf()

        assertTrue(
            "the else branch must still have a body of its own, or a refused attach falls out of the " +
                "loop with nothing counted for it",
            loop.refused.isNotEmpty(),
        )
        assertTrue(
            "a picture the device refused has to count into the missing number inside the else branch; " +
                "without it that count stays zero and the screen prints the success tone over a picture " +
                "that is gone",
            MISSING_INCREMENT in loop.refused,
        )
        assertEquals(
            "the missing picture is counted once in the whole loop, so no other line of it can be what " +
                "earns the assertion above",
            1,
            loop.loopBody.count { it == MISSING_INCREMENT },
        )
        assertFalse(
            "a picture that was stored is not a missing one",
            loop.stored.any { it.contains("missing") },
        )
        val section = restorePictureSection()
        assertTrue(
            "the number the screen reads must be the one this loop counts, or the count is never shown",
            section.contains(OUTCOME_MARKER) && section.contains("imagesMissing = missing"),
        )
    }

    /**
     * The control for the case above, read from the same two branches rather than from a run:
     * whatever the device stored is counted as restored, and a refused picture is counted as missing
     * and nowhere else. [CloudBackupEngine.restore] cannot be executed here, so this says which
     * counter each branch touches — not that a restore reported two different totals.
     */
    @Test
    fun theStoredBranchCountsRestoredAndTheRefusedBranchCountsOnlyMissing() {
        val loop = attachBranchesOf()

        assertTrue(
            "every attach that answered with a row is one restored picture",
            RESTORED_INCREMENT in loop.stored,
        )
        assertFalse(
            "the refusal branch must not count anything as restored",
            loop.refused.any { it.contains("images") },
        )
        assertEquals(
            "a refused picture is counted once, not twice",
            1,
            loop.loopBody.count { it == MISSING_INCREMENT },
        )
    }

    /**
     * The two branches of the restore's picture loop — what runs when
     * `ReceiptMediaStore.attach` answered with a row, and what runs when it answered null — read
     * out of the engine's own source, because [CloudBackupEngine.restore] cannot be called from a
     * plain JVM test: it wants a `Context`, a Room database and a live socket.
     *
     * Comment lines are dropped before the braces are matched, not after, so a brace inside a
     * comment cannot move the end of the slice and no prose can satisfy the assertions above. The
     * two branches are then read apart, so a counter written anywhere else in the loop cannot pass
     * for the refused branch counting its picture.
     * Mirrors `AutoBackupChangedOnlyGuardTest.bodyOf`, which is private to that class.
     */
    private fun attachBranchesOf(): AttachLoop {
        val section = restorePictureSection()
        // The lambda's own brace is the last character of the marker, and it is the brace the loop
        // of braces has to be counted from — the `if` inside it closes at the same depth.
        val open = section.indexOf(LOOP_MARKER) + LOOP_MARKER.lastIndexOf('{')
        var cursor = open
        var depth = 0
        while (cursor < section.length) {
            val char = section[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        assertTrue("the picture loop has no body to read", cursor < section.length)
        val body = section.substring(open + 1, cursor)
        // Every line of the section is trimmed, so the else branch is the whole `} else {` line and
        // the two halves of that split are the two branches of the one `if`. Each side drops its own
        // braces and condition line, which is what keeps a counter inside a branch from also being
        // read as the other branch's counter.
        val branches = body.split(ELSE_MARKER)
        assertEquals(
            "the loop must keep an else branch for a refused attach, or the refusal is dropped",
            2,
            branches.size,
        )
        return AttachLoop(
            loopBody = body.codeLines(),
            stored = branches[0].codeOnly().codeLines(),
            refused = branches[1].codeOnly().codeLines(),
        )
    }

    /** The picture loop read three ways: whole, and split into the branch that stored and the one that refused. */
    private class AttachLoop(
        val loopBody: List<String>,
        val stored: List<String>,
        val refused: List<String>,
    )

    /** The comment-free text between the picture loop and the catch that swallows a failure. */
    private fun restorePictureSection(): String {
        val code = sourceOf("auth/CloudBackupEngine.kt").readText()
        assertEquals(
            "the marker this test slices on must name exactly one place, or the first match could be " +
                "judged instead of the intended one",
            1,
            code.split(LOOP_MARKER).size - 1,
        )
        val start = code.indexOf(LOOP_MARKER)
        val end = code.indexOf(CATCH_MARKER, start)
        assertTrue("no $CATCH_MARKER after the picture loop", end > start)
        return code.substring(start, end).lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /** One branch of an if/else, with its own braces and its condition line taken off. */
    private fun String.codeOnly(): String =
        substringAfter('{', this).substringBeforeLast('}').trim()

    /** A slice read as whole code lines, so a counter has to be a statement of its own to be found. */
    private fun String.codeLines(): List<String> =
        lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    /**
     * A production source file, tried from the module directory a test task runs in and from the
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing. Mirrors `AutoBackupChangedOnlyGuardTest.sourceOf`, which is private to that
     * class and not this file's.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    private companion object {
        const val LOOP_MARKER = "downloaded.forEach { (media, jpeg, driveId) ->"
        const val ELSE_MARKER = "} else {"
        const val OUTCOME_MARKER = "SyncOutcome.CloudRestored("
        const val CATCH_MARKER = "} catch (error: Exception) {"

        /** The one statement that may count a picture the device stored. */
        const val RESTORED_INCREMENT = "images += 1"

        /** The one statement that may count a picture the device refused. */
        const val MISSING_INCREMENT = "missing += 1"
    }
}
