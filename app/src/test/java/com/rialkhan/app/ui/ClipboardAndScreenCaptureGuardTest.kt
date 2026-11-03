package com.rialkhan.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S-01 and S-02, the two cheap leaks of the 2026-11-02 security plan, held by their wiring.
 *
 * Neither rule is callable on a JVM. [com.rialkhan.app.MainActivity] needs a window and a clipboard
 * needs a device, and [com.rialkhan.app.ui.viewmodel.MainViewModel] is an `AndroidViewModel` over a
 * Room database with no Robolectric jar resolvable on this host
 * ([com.rialkhan.app.ui.viewmodel.GeminiProbeNoKeyGuardTest] records that measurement). So the rule is
 * read off the production source the way
 * [com.rialkhan.app.auth.RestoreCommitBoundaryGuardTest] reads the restore: sliced out of the one
 * function that owns it, from markers each case first asserts to name exactly one place — never a
 * phrase found anywhere in the file, and never inside a comment, since prose describing a promise is
 * not the promise.
 *
 * What these four cases keep shut, in the plan's own terms: after a save no other app may see the key
 * (acceptance test 1), and in the recents strip and in any screenshot the image must be black
 * (acceptance test 2). Both still owe their device proof — this file stops the leaks from silently
 * coming back in source.
 */
class ClipboardAndScreenCaptureGuardTest {

    /**
     * S-02 — the flag is set on the activity's own window, in exactly one statement, before the
     * composition starts.
     *
     * "Whole app, not just the money screens" is the plan's strict default and the shape the contract
     * hands over, so both the single statement and its position are pinned: a flag set after
     * `setContent` would leave the first frame capturable, and a second place setting it is how a later
     * screen-scoped relaxation gets smuggled in. The flag is named twice because that is what setting a
     * window flag looks like — the constant as the mask and as the mask bits — and exactly those two
     * mentions are allowed anywhere in the file.
     */
    @Test
    fun theMainWindowIsMarkedUncaptureableOnceBeforeTheUiIsDrawn() {
        val activity = sourceOf(MAIN_ACTIVITY)
        val onCreate = bodyOf(activity, "override fun onCreate(")

        assertTrue(
            "onCreate no longer sets its own content, so the ordering below would judge nothing",
            onCreate.contains(CONTENT_VIEW_MARKER),
        )
        val flagLines = onCreate.lines().filter { it.contains(SECURE_FLAG) }
        assertEquals("the secure flag may be set by exactly one statement of the onCreate body", 1, flagLines.size)
        assertEquals(
            "that statement is the whole file's only mention of the flag, mask and mask bits alike",
            2,
            countOf(codeOnly(activity), SECURE_FLAG),
        )
        assertEquals(
            "the flag goes on this activity's window through setFlags, which is the whole-app default the " +
                "plan picked; found: ${flagLines.single()}",
            SECURE_STATEMENT,
            flagLines.single(),
        )
        assertTrue(
            "the flag must be on the window before the composition is handed over, or the first frame is " +
                "capturable: $flagLines",
            onCreate.indexOf(SECURE_FLAG) < onCreate.indexOf(CONTENT_VIEW_MARKER),
        )
    }

    /**
     * S-01, the call site — the wipe runs on the accepted key only, right after the store, and from one
     * place.
     *
     * The plan's rule is "after a successful save the clipboard must not hold the key", and the only arm
     * that is a successful save is `KeyProbeResult.Ok`. Both names have to sit inside this one function's
     * body: a wipe wired to a different function could run for a key that was never stored, and a second
     * call site is how one of them ends up on a refused arm. A key Google turned down must stay exactly
     * where it is — the person may well copy it again.
     */
    @Test
    fun theWipeFollowsTheStoredKeyInsideTheAcceptedArm() {
        val model = sourceOf(MAIN_VIEW_MODEL)
        val body = bodyOf(model, "fun checkAndSaveGeminiKey(")

        val accepted = body.indexOf("KeyProbeResult.Ok -> {")
        val store = body.indexOf(STORE_CALL)
        val wipe = body.indexOf(WIPE_CALL)
        assertTrue("the accepted arm is gone, so nothing here can be judged", accepted >= 0)
        assertTrue("a key Google accepted no longer reaches the store", store >= 0)
        assertTrue("the key is stored and then left in the clipboard for every other app to read", wipe >= 0)
        assertTrue("the wipe does not sit inside the accepted arm", accepted < store)
        assertTrue("the clipboard is touched before the key is stored, so a refused store could wipe it", store < wipe)
        val between = body.substring(store + STORE_CALL.length, wipe)
        assertTrue("something other than the store stands between the store and the wipe: $between", between.isBlank())
        assertEquals("exactly one call site may wipe the clipboard", 1, countOf(codeOnly(model), WIPE_CALL))
        assertEquals(
            "the wipe is one helper, defined exactly once, so there is no second clearing path",
            1,
            countOf(codeOnly(model), "private fun clearClipboardIfKey("),
        )
    }

    /**
     * S-01, the version guard — `clearPrimaryClip()` is API 33 and this app's floor is 24, so the call
     * may run only where the framework has it, and older releases must get an empty clip instead.
     *
     * Without the guard the very first successful save throws on a pre-33 handset, and the crash lands on
     * the success path, which is the worst place in the wizard for it. Asserting that the SDK check sits
     * in front of the clear — not just that both strings are somewhere in the helper — is what keeps the
     * guard from being decorative or from sliding below the call it protects.
     */
    @Test
    fun theClearRunsOnlyWhereTheFrameworkOwnsIt() {
        val helper = bodyOf(sourceOf(MAIN_VIEW_MODEL), "private fun clearClipboardIfKey(")

        val versionCheck = helper.indexOf("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {")
        val clear = helper.indexOf("clipboard.clearPrimaryClip()")
        val emptyClip = helper.indexOf("clipboard.setPrimaryClip(ClipData.newPlainText(\"\", \"\"))")
        assertEquals("the release gate is asked in exactly one place", 1, countOf(helper, TIRAMISU_GUARD))
        assertTrue("no API-level check, so the pre-33 releases reach a method they do not have", versionCheck >= 0)
        assertTrue("the API 33 clear is gone", clear >= 0)
        assertTrue("the clear runs whatever the release is", versionCheck < clear)
        assertTrue("older releases are not handed an empty clip, so the key survives the save", emptyClip >= 0)
        assertTrue("the fallback runs ahead of the gate that decides between the two", versionCheck < emptyClip)
        assertEquals("exactly one clear call", 1, countOf(helper, "clearPrimaryClip()"))
    }

    /**
     * S-01, the half that keeps the fix from becoming a new defect — a clip that is not this key is the
     * person's own copying and must be left alone.
     *
     * The wizard is not the only thing that writes the clipboard, and the key can also be typed into the
     * field while the clip still holds someone's IBAN. So the comparison against the key that was really
     * stored has to short-circuit every clearing path, ahead of both the API 33 call and the empty-clip
     * fallback. Dropping it reddens this case, and so does widening it to "wipe whatever is there".
     */
    @Test
    fun aClipThatDoesNotHoldThisKeyIsLeftAlone() {
        val helper = bodyOf(sourceOf(MAIN_VIEW_MODEL), "private fun clearClipboardIfKey(")

        val guard = helper.indexOf(KEY_MATCH_GUARD)
        assertTrue(
            "the clip is wiped without proving it holds this key, so the person's own copying goes with " +
                "it: ${helper.lines().filter { it.contains("if (") }}",
            guard >= 0,
        )
        assertEquals(
            "the wipe is compared against one value, the key this call stored, and never against a second",
            1,
            countOf(helper, KEY_MATCH_GUARD),
        )
        assertTrue(
            "the match test is asked after the API 33 clear, so the clear already ran",
            guard < helper.indexOf("clipboard.clearPrimaryClip()"),
        )
        assertTrue(
            "the match test is asked after the empty-clip fallback, so that write already ran",
            guard < helper.indexOf("clipboard.setPrimaryClip(ClipData.newPlainText(\"\", \"\"))"),
        )
        assertTrue(
            "the clip is not read and trimmed the way the wizard reads it, so a wrapped line would never " +
                "match and the key would stay in the buffer",
            helper.contains("coerceToText") && helper.contains(".trim()"),
        )
    }

    /**
     * The body of one production function, comment lines dropped and braces matched. Comments are dropped
     * for the same reason
     * [com.rialkhan.app.ui.viewmodel.GeminiProbeNoKeyGuardTest] drops them: the prose that describes a
     * promise must not be what satisfies the check for it.
     */
    private fun bodyOf(source: File, signature: String): String {
        val code = source.readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match " +
                "could be judged instead of the intended one",
            1,
            countOf(code, signature),
        )
        val open = code.indexOf('{', code.indexOf(signature))
        var cursor = open
        var depth = 0
        var closed = false
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') {
                depth++
            } else if (char == '}') {
                depth--
                if (depth == 0) {
                    closed = true
                    break
                }
            }
            cursor++
        }
        assertTrue("the body of $signature never closes, so this slice would judge nothing", closed)
        return code.substring(open + 1, cursor).lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    private fun countOf(haystack: String, needle: String): Int =
        if (haystack.isEmpty() || needle.isEmpty()) 0 else haystack.split(needle).size - 1

    /** A production file with its comment lines dropped, so no case below can be satisfied by prose. */
    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    /**
     * One production source file, tried from the module directory a test task runs in and from the
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by reading
     * nothing. Mirrors RestoreCommitBoundaryGuardTest.sourceOf, which is private to that class.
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
        const val MAIN_ACTIVITY = "MainActivity.kt"
        const val MAIN_VIEW_MODEL = "ui/viewmodel/MainViewModel.kt"

        /** The window flag of S-02, and the one statement allowed to set it. */
        const val SECURE_FLAG = "FLAG_SECURE"
        const val SECURE_STATEMENT =
            "window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)"
        const val CONTENT_VIEW_MARKER = "setContent {"

        /** The store the wipe has to follow, the wipe itself, and the release gate that bounds it. */
        const val STORE_CALL = "setGeminiApiKey(cleaned)"
        const val WIPE_CALL = "clearClipboardIfKey(cleaned)"
        const val TIRAMISU_GUARD = "Build.VERSION_CODES.TIRAMISU"

        /** The comparison that keeps a stranger's clip standing. */
        const val KEY_MATCH_GUARD = "if (text != key) return"
    }
}
