package com.rialkhan.app.auth

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JUnit over the two sentences a failed restore prints — no Android, no Room, no socket.
 *
 * [CloudBackupEngine.restore] cannot be called from a JVM test: it wants a `Context`, a Room database
 * and a live Drive session, and this host cannot fetch Robolectric's android-all jar at all. So the
 * rule is held the way [PreRestoreSnapshotPruningTest] holds the picture count — sliced out of the
 * engine's own source, from markers each case first asserts to name exactly one place.
 *
 * The rule: the commit of `database.withTransaction { ... }` is the point of no return. Until it
 * closes the tables still hold the rows this device had; once it closes they hold the incoming ones.
 * A single `catch` over both sides therefore prints "your data was preserved" for half of its own
 * range, which is the defect these cases keep shut.
 *
 * The third case is the one that catches a hand-typed Persian character: both sentences are held as
 * `\u` codepoint escapes, decoded here and compared against the same escapes written again in this
 * file, so a wrong codepoint fails the build instead of reaching a screen.
 *
 * The general catch in front of the commit belongs to the readCloudPayload decode, which runs before
 * any device write; it is outside both regions and outside this rule.
 */
class RestoreCommitBoundaryGuardTest {

    /**
     * The kept sentence may guard only the region that ends at the commit, and everything that runs
     * after the commit must sit behind the replaced sentence instead.
     *
     * Reading it as a placement of statements, not as a phrase found somewhere in the function: the
     * picture work and the fingerprint read have to fall on the far side of the kept sentence's
     * `catch`, because a throw from any of them happens when the incoming rows are already installed.
     */
    @Test
    fun theSentenceThatPromisesUntouchedDataGuardsOnlyTheRegionThatEndsAtTheCommit() {
        val (pre, post) = regionsOf(restoreSource())

        assertTrue("the commit itself must be inside the region the kept sentence guards", pre.contains(COMMIT_MARKER))
        assertEquals("the kept sentence guards exactly one region", 1, occurrencesOf(pre, KEPT_SENTENCE))
        assertEquals("nothing may promise untouched data past the commit", 0, occurrencesOf(pre, REPLACED_SENTENCE))
        POST_COMMIT_STATEMENTS.forEach { statement ->
            assertFalse(
                "post-commit work cannot be guarded by the sentence that promises the old rows survived: $statement",
                pre.contains(statement),
            )
        }

        POST_COMMIT_STATEMENTS.forEach { statement ->
            assertTrue("the post-commit region must still hold $statement", post.contains(statement))
        }
        assertEquals("the replaced sentence guards exactly one region", 1, occurrencesOf(post, REPLACED_SENTENCE))
        assertEquals(
            "the replaced sentence must not appear before the commit, where nothing has been replaced yet",
            0,
            occurrencesOf(post, KEPT_SENTENCE),
        )

        assertFalse(
            "the kept sentence's catch has to close before the next guarded block opens, or the two " +
                "regions are one region again: ${pre.substring(pre.indexOf(KEPT_SENTENCE))}",
            pre.substring(pre.indexOf(KEPT_SENTENCE)).contains("try {"),
        )
        assertEquals(
            "both catch bodies keep the existing reason suffix, so the screen still shows what threw",
            2,
            occurrencesOf(pre + post, USAGE_SUFFIX),
        )
    }

    /**
     * A restore may add a picture, never delete one it did not bring back.
     *
     * The kept sentence this file's first case protects promises the device's data survived a failed
     * restore. The same promise has to hold on the success path, and it did not while the picture work
     * opened by wiping the device's own receipt files: a manifest picture the cloud could not hand
     * back was destroyed locally by the very attempt to restore it. The second half pins the abort
     * that keeps that promise honest — a missing picture stops the restore before the point of no
     * return, so nothing is replaced and nothing is deleted.
     */
    @Test
    fun theRestoreNeverDeletesAPictureItDidNotBringBack() {
        val restore = restoreSource()
        val (_, post) = regionsOf(restore)

        assertFalse(
            "the restore deletes the device's own receipt files, so a picture the backup does not " +
                "hold is destroyed by the attempt to restore it",
            restore.contains("mediaStore.clearAll()"),
        )
        val abort = exactlyOne(restore, "if (missing > 0)")
        val commit = exactlyOne(restore, COMMIT_MARKER)
        assertTrue(
            "a picture missing from the backup has to stop the restore before the transaction, or " +
                "the rows are replaced around files the cloud never had",
            abort < commit,
        )
        assertTrue(
            "the pictures the cloud did bring back are still attached after the commit",
            post.contains("downloaded.forEach"),
        )
    }

    /**
     * A cancelled coroutine is not a failed restore. Each of the two regions rethrows
     * `CancellationException` ahead of its general `catch`, so tearing the caller down propagates
     * instead of being reported as a restore that lost or replaced data.
     *
     * The rethrow is read from the text between the two catches, and that text is also asserted to
     * carry no outcome of its own — a branch that both rethrows and builds a [SyncOutcome] is the
     * swallow this case exists to forbid.
     */
    @Test
    fun bothRegionsRethrowACancellationBeforeTheyReportAFailure() {
        val restore = restoreSource()
        val (pre, post) = regionsOf(restore)

        assertEquals(
            "a cancellation is rethrown in exactly the two restore regions",
            2,
            occurrencesOf(restore, CANCELLATION_CATCH),
        )
        listOf("the pre-commit region" to pre, "the post-commit region" to post).forEach { (name, region) ->
            val cancelled = exactlyOne(region, CANCELLATION_CATCH)
            val general = exactlyOne(region, GENERAL_CATCH)
            assertTrue("$name: its cancellation catch must sit in front of the general catch", cancelled < general)
            val between = region.substring(cancelled, general)
            assertTrue("$name: the cancellation catch must rethrow its error: $between", between.contains("throw error"))
            assertFalse(
                "$name: a cancelled coroutine must not be turned into a reported outcome: $between",
                between.contains("SyncOutcome"),
            )
        }
    }

    /**
     * The two sentences are exactly the codepoint escapes the delivery was given, rendered.
     *
     * Checked twice on purpose, from opposite directions: the file's own escape text must equal the
     * contract's escape text character for character, and the characters that escape names must equal
     * the characters this file's own escape literal names. A mistyped or reordered codepoint breaks
     * one of the two, and a Persian character typed by hand instead of escaped breaks the shape check
     * that runs before either.
     */
    @Test
    fun theTwoSentencesAreExactlyTheContractsCodepointEscapes() {
        val code = sourceOf(SOURCE).readText()
        val kept = escapeRunOf(code, KEPT_SENTENCE)
        val replaced = escapeRunOf(code, REPLACED_SENTENCE)

        assertEquals(KEPT_EXPECTED, renderEscapes(kept))
        assertEquals(REPLACED_EXPECTED, renderEscapes(replaced))
        assertFalse(
            "the two sentences cannot render to the same characters, or one of them says nothing new",
            renderEscapes(kept) == renderEscapes(replaced),
        )
        assertFalse(
            "the promise the user reads must exist only as escapes, so no second hand-typed copy can " +
                "drift away from the constant",
            code.contains(KEPT_EXPECTED) || code.contains(REPLACED_EXPECTED),
        )
    }

    /** The restore function's own text, so a marker elsewhere in the file cannot be mistaken for it. */
    private fun restoreSource(): String {
        val code = sourceOf(SOURCE).readText()
        val start = code.indexOf(RESTORE_MARKER)
        assertTrue("no $RESTORE_MARKER in $SOURCE", start > 0)
        val end = code.indexOf(RESTORE_END_MARKER, start)
        assertTrue("no $RESTORE_END_MARKER after the restore function", end > start)
        return code.substring(start, end)
    }

    /**
     * The two guarded regions, cut at the commit: the block the kept sentence guards, and everything
     * from the post-commit `try` to the end of the function.
     *
     * The pre-commit region is found by walking back from the transaction to the `try {` that opens
     * it, so a statement placed inside that block is read as inside it — which is what makes moving
     * the post-commit work back in there show up here instead of passing unnoticed.
     */
    private fun regionsOf(restore: String): Regions {
        val commit = exactlyOne(restore, COMMIT_MARKER)
        val postOpen = exactlyOne(restore, POST_COMMIT_TRY)
        val preOpen = restore.lastIndexOf("try {", commit)
        assertTrue("the transaction is not inside a guarded block of its own", preOpen in 1 until postOpen)
        return Regions(preCommit = restore.substring(preOpen, postOpen), postCommit = restore.substring(postOpen))
    }

    /** The region before the commit and the region after it. */
    private data class Regions(val preCommit: String, val postCommit: String)

    /** The quoted value of one of the two constants, which has to be a pure run of `\uXXXX` escapes. */
    private fun escapeRunOf(code: String, name: String): String {
        val declaration = code.substringAfter("const val $name =")
        val value = declaration.lineSequence().map { line: String -> line.trim() }.first { line: String -> line.isNotEmpty() }
        assertTrue(
            "$name must be written as one unbroken run of \\u codepoint escapes, never as typed " +
                "characters; was: $value",
            ESCAPE_RUN.matches(value),
        )
        return value.removeSurrounding("\"")
    }

    /** The characters an escape run names, read the way the Kotlin lexer reads it. */
    private fun renderEscapes(run: String): String {
        assertEquals("an escape run is a whole number of six-character codepoints", 0, run.length % ESCAPE_LENGTH)
        val chars = StringBuilder()
        var cursor = 0
        while (cursor < run.length) {
            assertTrue("not an escape at $cursor of $run", run.startsWith("\\u", cursor))
            chars.append(run.substring(cursor + 2, cursor + ESCAPE_LENGTH).toInt(16).toChar())
            cursor += ESCAPE_LENGTH
        }
        return chars.toString()
    }

    /** A needle that has to name one place, returned as its index — a second match is a broken slice. */
    private fun exactlyOne(haystack: String, needle: String): Int {
        val count = occurrencesOf(haystack, needle)
        assertEquals("$needle must name exactly one place in the restore function, found $count", 1, count)
        return haystack.indexOf(needle)
    }

    private fun occurrencesOf(haystack: String, needle: String): Int =
        if (haystack.isEmpty() || needle.isEmpty()) 0 else haystack.split(needle).size - 1

    /**
     * A production source file, tried from the module directory a test task runs in and from the
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing. Mirrors PreRestoreSnapshotPruningTest.sourceOf, which is private to that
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
        const val SOURCE = "auth/CloudBackupEngine.kt"
        const val RESTORE_MARKER = "suspend fun restore(): SyncOutcome"
        const val RESTORE_END_MARKER = "// ---- the wire"
        const val COMMIT_MARKER = "database.withTransaction {"
        const val POST_COMMIT_TRY = "return@withContext try {"
        const val CANCELLATION_CATCH = "catch (error: CancellationException) {"
        const val GENERAL_CATCH = "catch (error: Exception) {"
        const val KEPT_SENTENCE = "RESTORE_FAILED_DATA_KEPT_FA"
        const val REPLACED_SENTENCE = "RESTORE_FAILED_DATA_REPLACED_FA"

        /** The reason suffix both catch bodies keep. */
        const val USAGE_SUFFIX = ": \${error.localizedMessage}\""

        /** Everything the restore does after the commit, which must never sit behind the kept sentence. */
        val POST_COMMIT_STATEMENTS = listOf(
            "downloaded.forEach",
            "backupFingerprintOf(",
            "SyncOutcome.CloudRestored(",
        )

        val ESCAPE_RUN = Regex("""^"(\\u[0-9a-fA-F]{4})+"${'$'}""")

        private const val ESCAPE_LENGTH = 6

        /** The two sentences, written the same way the file writes them: escapes, never typed characters. */
        const val KEPT_EXPECTED =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u0646\u0627\u0645\u0648\u0641\u0642\u0020\u0628\u0648\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062d\u0641\u0638\u0020\u0634\u062f\u0646\u062f"

        const val REPLACED_EXPECTED =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u06a9\u0627\u0645\u0644\u0020\u0646\u0634\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062c\u0627\u06cc\u06af\u0632\u06cc\u0646\u0020\u0634\u062f\u0647\u200c\u0627\u0646\u062f"
    }
}
