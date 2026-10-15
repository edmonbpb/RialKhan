package com.rialkhan.app.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-38 — the half of the landed fix that nothing was holding.
 *
 * [LocalBackupBannerStaysWithItsCardTest] pins where the backup result banner sits inside `BackupTab`,
 * but it slices that one function body and never asks whether the tab is mounted inside content that
 * scrolls at all. That question IS the defect: the register measured a banner the owner reached only
 * after two scrolls, and a notice composed outside a scroll container can never be brought into view by
 * anything, on any screen height. This guard pins the mechanism the landed fix actually uses — the tab
 * is composed inside the settings screen's `verticalScroll` column (SettingsScreen.kt:136-153), and the
 * banner is reachable at all only because that column exists.
 *
 * A WIRING guard, not a behaviour proof, and it says so: nothing on a plain JVM paints a Column.
 * Robolectric is declared in app/build.gradle.kts:229 but resolves no android-all jar on this host
 * (ScrollAnchorTest.kt:13; ReceiptMediaStoreTest.kt:26), so the established pattern for "this wiring
 * must not silently move" is to read the production text, as CameraWindowAndSupportFlagsTest and
 * ManualScreenOrderTest do. Whether one press shows the answer without scrolling is still the device
 * question the row's own acceptance cell names, and the height rule it asks for is not measurable here.
 *
 * Break that reddens this, in one line: move `else -> BackupTab(viewModel = viewModel)` (SettingsScreen.kt:151)
 * out of the scrolled `Column` and into the outer non-scrolling `Column` at
 * :103. It still compiles, the tab still paints its banner under its card so
 * [LocalBackupBannerStaysWithItsCardTest] stays green, and this guard goes red. Deleting
 * `.verticalScroll(rememberScrollState())` at :139 reddens it the same way.
 *
 * No Persian is typed here: every needle below is a code token, so nothing in this file can corrupt a
 * production string, and no assertion can be satisfied by prose.
 */
class BackupResultNoticeIsInsideScrolledContentTest {

    @Test
    fun theTabThatPaintsTheNoticeIsMountedInsideContentThatCanScroll() {
        val code = sourceOf(SETTINGS_SCREEN).readText()
        val containers = scrolledContentRegions(code)
        val call = indexOfOnly(code, BACKUP_TAB_CALL)
        val enclosing = containers.filter { (open, close) -> call in open until close }

        assertTrue(
            "the backup tab is not inside any vertically scrollable content, so the result notice it " +
                "paints has nothing that could ever bring it into view - that is the B-38 defect with " +
                "the scroll removed. Scroll containers found in this file: ${containers.size}",
            enclosing.isNotEmpty(),
        )
        val region = enclosing.first()
        assertTrue(
            "the matched scroll region reaches past the backup tab's own declaration, so the brace " +
                "matcher ran off its container and this guard would be judging the tail of the file",
            !code.substring(region.first, region.second).contains(BACKUP_TAB_DECL),
        )
    }

    @Test
    fun theNoticePaintedByThatTabIsTheBackupOutcomeBanner() {
        // Without this, the assertion above only proves some tab called BackupTab sits in scrolled
        // content; it would stay green if the outcome notice itself left that tab for a snackbar or a
        // dialog the scroll never carries.
        val body = bodyOf(SETTINGS_SCREEN, BACKUP_TAB_DECL)

        assertTrue(
            "BackupTab no longer reads the backup outcome flow, so the banner below is not the " +
                "result notice this guard is about",
            body.contains(OUTCOME_STATE),
        )

        val notice = indexOfOnly(body, NOTICE_OPEN)
        val nextCodeLine = body.substring(notice)
            .lineSequence()
            .drop(1)
            .firstOrNull { it.isNotBlank() }
            ?.trim()
        assertTrue(
            "nothing at all follows the backup outcome in the tab, so it paints no notice any more",
            nextCodeLine != null,
        )
        assertTrue(
            "the backup outcome no longer paints a banner first - what comes straight after it is: " +
                nextCodeLine,
            nextCodeLine!!.startsWith("NoticeBanner("),
        )
    }

    // ================================================================
    // Helpers — the repo's own way of reading one production function without letting a comment, or a
    // path that resolves to nothing, answer the question.
    // ================================================================

    /**
     * Content region of every `verticalScroll` container in the file: the first `{` after the modifier
     * call, brace-matched to its close. A modifier chain never opens a brace before its container's
     * content lambda, so the first one is the container the call is attached to.
     */
    private fun scrolledContentRegions(code: String): List<Pair<Int, Int>> {
        val regions = mutableListOf<Pair<Int, Int>>()
        var at = code.indexOf(SCROLL_CALL)
        while (at >= 0) {
            val open = code.indexOf('{', at)
            assertTrue(
                "a $SCROLL_CALL call has no opening brace after it, so it is no longer attached to a " +
                    "container: $open",
                open > 0,
            )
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
            assertTrue(
                "the brace matcher never closed the scrolled container, so the region handed back is " +
                    "the rest of the file and every assertion built on it would be judging nothing",
                cursor < code.length && code[cursor] == '}',
            )
            regions += (open + 1) to cursor
            at = code.indexOf(SCROLL_CALL, at + SCROLL_CALL.length)
        }
        return regions
    }

    private fun indexOfOnly(code: String, needle: String): Int {
        assertEquals(
            "the needle this guard slices on must appear exactly once, or the first match would be " +
                "judged instead of the intended one: $needle",
            1,
            code.split(needle).size - 1,
        )
        return code.indexOf(needle)
    }

    private fun bodyOf(relativeUnderMain: String, signature: String): String {
        val code = sourceOf(relativeUnderMain).readText()
        assertEquals(
            "the signature this guard slices on must name exactly one function",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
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

    private fun sourceOf(relativeUnderMain: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativeUnderMain")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativeUnderMain")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativeUnderMain under ${System.getProperty("user.dir")} — this guard would " +
                    "otherwise pass by reading nothing",
            )
        }
    }

    private companion object {
        const val SETTINGS_SCREEN = "ui/screens/SettingsScreen.kt"

        /** Dot and call paren, so neither the import line nor a prose mention of the modifier counts. */
        const val SCROLL_CALL = ".verticalScroll("

        /** The call site, which the declaration at `private fun BackupTab(` cannot be mistaken for. */
        const val BACKUP_TAB_CALL = "BackupTab(viewModel = viewModel)"

        const val BACKUP_TAB_DECL = "private fun BackupTab("

        const val NOTICE_OPEN = "outcome?.let { result ->"

        const val OUTCOME_STATE = "viewModel.backupOutcome"
    }
}
