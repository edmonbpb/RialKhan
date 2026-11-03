package com.rialkhan.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S-05, the UI half of the dual-witness rule, held by its wiring.
 *
 * The rule is "no amount may be shown as certain unless two independent witnesses agree" and, above
 * the threshold, "the user has said so". The engine's verdict is judged by
 * [com.rialkhan.app.domain.vision.WitnessComparisonTest]; nothing here can call Compose on a JVM, so
 * the screen's half is read off the production source the way
 * [com.rialkhan.app.ui.ClipboardAndScreenCaptureGuardTest] reads MainActivity: sliced to the one
 * function or call site that owns the rule, from markers each case first asserts to name exactly one
 * place — never a phrase found anywhere in the file, and never inside a comment.
 *
 * What these cases keep shut, in the plan's own terms: the amount card can name a state other than
 * «قطعی» (label override), the scan screen actually hands that override the disagree and
 * needs-confirmation states, and the save button cannot save while a confirmation is still owed.
 */
class ScanWitnessUiGuardTest {

    /**
     * The card's badge is allowed to say something other than the default: the signature must declare
     * the override parameter, and the badge text must come from it. Removing the parameter or
     * hardcoding the text again turns this red.
     */
    @Test
    fun theAmountCardBadgeCanSaySomethingOtherThanCertain() {
        val glass = codeOnly(sourceOf(GLASS_COMPONENTS))
        val signature = glass.substringAfter("fun PersianAmountCard(").substringBefore("{")
        assertTrue(
            "PersianAmountCard no longer declares labelOverride, so the uncertain state has no way " +
                "onto the badge",
            signature.contains("labelOverride: String? = null"),
        )
        val card = bodyOfText(glass, "fun PersianAmountCard(")
        assertTrue(
            "the badge ignores the override it is handed",
            card.contains("labelOverride ?:"),
        )
        assertTrue(
            "the default text was removed instead of kept as the fallback",
            card.contains(CERTAIN_BADGE),
        )
    }

    /**
     * The scan screen must hand the override the two non-certain witness states: disagreement prints
     * «نامطمئن», the above-threshold reading prints «نیازمند تأیید». Both branches are pinned, since
     * either one missing would show «قطعی» on exactly the receipts the rule exists for.
     */
    @Test
    fun theScanScreenNamesBothUncertainStatesOnTheBadge() {
        val screen = codeOnly(sourceOf(SCAN_SCREEN))
        assertTrue(
            "the scan screen no longer passes labelOverride to the amount card",
            screen.contains("labelOverride = when (amount.witnessState)"),
        )
        // Both arrow forms exist only inside the override's `when`: every other use of these states
        // on the screen compares with `==`, so each needle names exactly the badge mapping.
        assertTrue(
            "the disagreement state does not reach the badge override",
            screen.contains("WitnessState.DualDisagree ->"),
        )
        assertTrue(
            "the needs-confirmation state does not reach the badge override",
            screen.contains("WitnessState.NeedsManualConfirm ->"),
        )
        assertEquals(
            "the scan screen's call is the file's only PersianAmountCard call, so the pins above " +
                "judge one place",
            1,
            countOf(screen, "PersianAmountCard("),
        )
    }

    /**
     * The save gate, in both halves: the `enabled` expression and the early return. Deleting either
     * one turns its assertion red — this is the deliberate break the wave contract asks for, since a
     * gate that exists only in one of the two is either a dead button or a savable unconfirmed amount.
     */
    @Test
    fun theSaveButtonStaysLockedUntilTheConfirmationIsGiven() {
        val screen = sourceOf(SCAN_SCREEN)
        // The full needle including the confirmation conjunct: a gate line that stops at the unit
        // conjunct still contains the shorter prefix, so only the whole expression proves the lock.
        assertTrue(
            "the save button's enabled expression no longer requires the confirmation, so an " +
                "unconfirmed above-threshold amount can be saved",
            codeOnly(screen).contains(
                "enabled = headline != null && !headline.unitNeedsAChoice &&\n" +
                    "!headline.needsConfirmation",
            ),
        )
        val onClick = bodyOfText(codeOnly(screen), "onClick = {")
        val gate = onClick.indexOf("if (amount.needsConfirmation) return@Button")
        val unitGate = onClick.indexOf("if (amount.unitNeedsAChoice) return@Button")
        assertTrue("the onClick guard is gone, so the disabled state alone holds the gate", gate >= 0)
        assertTrue("the unit gate is gone, so this slice judges nothing", unitGate >= 0)
        assertTrue(
            "the confirmation gate must sit beside the unit gate, the pattern it mirrors",
            unitGate < gate,
        )
    }

    /**
     * The word the rule exists to keep off unverified receipts is written exactly once in the shared
     * components file — as the card's default — and the scan screen must not retype it, since a
     * second copy there would print «قطعی» straight past the override.
     */
    @Test
    fun theCertainBadgeIsDefaultedOnceAndNeverRetypedOnTheScanScreen() {
        val glass = codeOnly(sourceOf(GLASS_COMPONENTS))
        assertEquals(
            "the certain badge text must appear exactly once in GlassComponents, as the default",
            1,
            countOf(glass, CERTAIN_BADGE),
        )
        assertEquals(
            "the scan screen must not retype the certain badge text; it goes through the override",
            0,
            countOf(codeOnly(sourceOf(SCAN_SCREEN)), CERTAIN_BADGE),
        )
    }

    /**
     * The body of the function or lambda whose declaration [signature] names, comment lines dropped
     * and braces matched — the same reader ClipboardAndScreenCaptureGuardTest uses, so prose
     * describing a promise cannot satisfy a check for it. Takes already-`codeOnly` text so a caller
     * can slice a call site's surrounding lambda as well as a `fun`.
     */
    private fun bodyOfText(code: String, signature: String): String {
        val open = code.indexOf('{', code.indexOf(signature))
        assertTrue(
            "the signature this test slices on was not found: $signature",
            code.indexOf(signature) >= 0,
        )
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
        return code.substring(open + 1, cursor)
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
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing. Mirrors ClipboardAndScreenCaptureGuardTest.sourceOf.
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
        const val GLASS_COMPONENTS = "ui/components/GlassComponents.kt"
        const val SCAN_SCREEN = "ui/screens/ScanScreen.kt"

        /** The one word the rule exists to keep off unverified receipts, and its only home. */
        const val CERTAIN_BADGE = "معادل سازی قطعی"
    }
}
