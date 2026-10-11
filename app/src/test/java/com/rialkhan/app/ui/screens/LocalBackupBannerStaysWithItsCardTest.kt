package com.rialkhan.app.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-38 — the register asks for one guard: if the backup outcome banner is ever separated from the
 * local-backup card again, something must redden.
 *
 * This is a **wiring guard, not a behaviour guard**: it reads the order of nodes inside one composable
 * body off disk, because nothing on a plain JVM paints a Column. What it does prove is the exact thing
 * the measured defect was — the banner was the LAST node of `BackupTab`, so on the owner's 1080x1920
 * phone the press that produced it was already off-screen when the answer arrived. A device press
 * still decides whether the banner is now genuinely in view; this guard only stops it drifting back.
 *
 * Persian needles are string literals sliced out of the production file they match, never retyped from
 * memory. This file is NOT pure ASCII: measured 2026-10-11 it carries them as raw text, and the count above U+007F
 * moves with this comment, so an edit here still has to be read back from disk and put through
 * tools/rtl_integrity.py — the sentence this one replaces promised a protection the file never had.
 */
class LocalBackupBannerStaysWithItsCardTest {

    /** The local-backup card, named by its own title rather than by a line number that moves. */
    private val localCardTitleFa =
        "پشتیبان‌گیری محلی"

    /** The two buttons the register says the banner must sit under. */
    private val exportButtonFa =
        "ساخت فایل پشتیبان"

    /**
     * The banner must come after both buttons of the local card and before the NEXT card, and it must
     * not be the last node in the function.
     *
     * Break that reddens this: move the `outcome?.let` block below the Drive card, or back to the end
     * of `BackupTab` where it was when the defect was measured.
     */
    @Test
    fun theOutcomeBannerIsPaintedDirectlyUnderTheCardWhoseButtonsSetIt() {
        val body = bodyOf("ui/screens/SettingsScreen.kt", "private fun BackupTab(")

        val cardOpen = body.indexOf("SectionCard(")
        assertTrue(
            "the first card of the backup tab is no longer the local-backup card, so this guard is " +
                "anchored on the wrong card: $cardOpen",
            cardOpen >= 0 && body.indexOf(localCardTitleFa) > cardOpen,
        )

        val banner = body.indexOf(BANNER_OPEN)
        assertTrue("the outcome banner is gone from BackupTab entirely", banner >= 0)
        assertEquals(
            "there is now more than one outcome banner node, so the first one is being judged "
            + "and the rest of this guard is reading the wrong place",
            1,
            body.split(BANNER_OPEN).size - 1,
        )

        val export = body.indexOf(exportButtonFa)
        assertTrue(
            "the banner no longer sits below the button that produced it — export at $export, " +
                "banner at $banner",
            export > cardOpen && banner > export,
        )

        val nextCard = body.indexOf("SectionCard(", banner)
        assertTrue(
            "the banner is the last node again (nothing follows it), which is exactly the 1080x1920 " +
                "defect: it lands below the fold with no card of its own to sit under",
            nextCard > banner,
        )
    }

    private companion object {
        const val BANNER_OPEN = "outcome?.let { result ->"
    }

    /**
     * One production function body, comment lines dropped and braces matched, so no promise here can
     * be satisfied by the prose that describes it. Same rule as
     * `ReceiptAnswerTruncationTest.bodyOf`; the sources live one level above the module Gradle runs in,
     * so both roots are tried, and a path that resolves to nothing throws instead of returning "".
     */
    private fun bodyOf(relativeUnderMain: String, signature: String): String {
        val code = sourceOf(relativeUnderMain).readText()
        assertTrue(
            "the signature this guard slices on must name exactly one function",
            code.split(signature).size - 1 == 1,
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
}
