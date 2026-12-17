package com.rialkhan.app.ui

import com.rialkhan.app.domain.vision.WitnessState
import com.rialkhan.app.ui.screens.amountConfirmQuestionFa
import com.rialkhan.app.ui.screens.trackingCodeDisplayFa
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-91 and B-71 remediation guards for ScanScreen.
 *
 * Nothing here can call Compose on a JVM, so the screen's wiring is read off the production source
 * the same way [ScanWitnessUiGuardTest] reads it: comment lines dropped, each rule sliced to the one
 * function or call site that owns it, and markers asserted to name exactly one place before slicing.
 * The pure helpers are called directly.
 */
class ScanWitnessRemediationTest {

    /**
     * B-91 — only digits are mapped to Persian; punctuation such as commas and hyphens survives
     * untouched, and blank or absent codes show nothing at all.
     */
    @Test
    fun trackingCodeDisplayFaMapsDigitsOnly() {
        assertEquals(
            "\u06f6\u06f9\u06f6\u06f6",
            trackingCodeDisplayFa("6966"),
        )
        assertEquals(
            "\u06f1\u06f2,\u06f3\u06f4\u06f5",
            trackingCodeDisplayFa("12,345"),
        )
        assertEquals(
            "A-\u06f6\u06f9\u06f6\u06f6",
            trackingCodeDisplayFa("A-6966"),
        )
        assertNull(trackingCodeDisplayFa(null))
        assertNull(trackingCodeDisplayFa(""))
        assertNull(trackingCodeDisplayFa("   "))
    }

    /**
     * B-91 — the store name and date-time rows stay raw, and only the tracking code row goes
     * through the digit-mapping helper; no other digit converter is reached anywhere on the screen.
     */
    @Test
    fun onlyTheTrackingCodeRowIsDigitConverted() {
        val screen = codeOnly(sourceOf(SCAN_SCREEN))
        assertEquals(
            "the store name row must be fed the raw value exactly once",
            1,
            countOf(screen, "MetaRow(StoreLabelFa, receipt.storeName)"),
        )
        assertEquals(
            "the date-time row must be fed the raw value exactly once",
            1,
            countOf(screen, "MetaRow(DateTimeLabelFa, receipt.dateTime)"),
        )
        assertEquals(
            "the tracking code row must go through trackingCodeDisplayFa exactly once",
            1,
            countOf(screen, "MetaRow(TrackingLabelFa, trackingCodeDisplayFa(receipt.trackingCode))"),
        )
        assertEquals(
            "the old shared digit converter must not appear on the scan screen",
            0,
            countOf(screen, "persianDigits("),
        )
        val start = screen.indexOf("internal fun trackingCodeDisplayFa(")
        assertTrue(
            "the trackingCodeDisplayFa definition was not found, so this guard would judge nothing",
            start >= 0,
        )
        val end = screen.indexOf("\n\n", start)
        assertTrue(
            "the trackingCodeDisplayFa definition never ends, so this guard would judge nothing",
            end > start,
        )
        val outsideDefinition = screen.removeRange(start, end)
        assertEquals(
            "no digit conversion may happen outside trackingCodeDisplayFa",
            0,
            countOf(outsideDefinition, "toPersianDigits("),
        )
    }

    /**
     * B-71 — a single-witness reading must not fall through to the certain badge: it is mapped to
     * the needs-confirmation badge, and every non-agree state names a non-null override.
     */
    @Test
    fun theSingleWitnessStateMapsToTheNeedsConfirmationBadge() {
        val screen = codeOnly(sourceOf(SCAN_SCREEN))
        assertEquals(
            "the single state must reach the needs-confirmation badge exactly once",
            1,
            countOf(screen, "WitnessState.Single -> WitnessConfirmBadgeFa"),
        )
        val marker = "labelOverride = when (amount.witnessState)"
        assertEquals(
            "the badge override marker must name exactly one place",
            1,
            countOf(screen, marker),
        )
        val overrideSlice = balancedFrom(screen, marker, '{', '}')
        for (state in listOf(
            "WitnessState.DualDisagree ->",
            "WitnessState.NeedsManualConfirm ->",
            "WitnessState.Single ->",
        )) {
            val index = overrideSlice.indexOf(state)
            assertTrue(
                "the badge override no longer maps $state",
                index >= 0,
            )
            val line = overrideSlice.substring(index).substringBefore('\n').substringBefore('}')
            assertFalse(
                "$state must not map to null, or the card falls back to the certain badge",
                line.contains("null"),
            )
        }
    }

    /**
     * B-71 — the manual-confirm question: a lone reading asks the user to stand in for the missing
     * second witness, while the threshold sentence stays for the above-threshold states. Every
     * state's wording is non-blank Persian script with no Arabic letters or doubled spaces.
     */
    @Test
    fun theSingleWitnessQuestionDiffersFromTheThresholdQuestion() {
        val single = amountConfirmQuestionFa(WitnessState.Single)
        val threshold = amountConfirmQuestionFa(WitnessState.NeedsManualConfirm)
        val disagree = amountConfirmQuestionFa(WitnessState.DualDisagree)
        assertNotEquals(
            "a lone reading must not reuse the above-threshold sentence",
            single,
            threshold,
        )
        assertEquals(
            "the above-threshold sentence must stay shared by the two threshold states",
            threshold,
            disagree,
        )
        for (state in WitnessState.entries) {
            val question = amountConfirmQuestionFa(state)
            assertTrue("$state produced blank wording", question.isNotBlank())
            assertFalse("$state wording contains an Arabic yeh", question.contains('\u064A'))
            assertFalse("$state wording contains an Arabic kaf", question.contains('\u0643'))
            assertFalse("$state wording contains an Arabic teh marbuta", question.contains('\u0629'))
            assertFalse("$state wording contains doubled spaces", question.contains("  "))
        }
    }

    /**
     * B-71 — AmountConfirmRow takes the witness state and asks the state-specific question; the
     * call site hands it the reading's own witness state.
     */
    @Test
    fun amountConfirmRowAsksTheStateSpecificQuestion() {
        val screen = codeOnly(sourceOf(SCAN_SCREEN))
        val signature = screen.substringAfter("fun AmountConfirmRow(").substringBefore("{")
        assertTrue(
            "AmountConfirmRow no longer takes witnessState: WitnessState",
            signature.contains("witnessState: WitnessState"),
        )
        val body = bodyOfText(screen, "fun AmountConfirmRow(")
        assertTrue(
            "AmountConfirmRow no longer prints the state-specific question",
            body.contains("NoticeBanner(text = amountConfirmQuestionFa(witnessState), tone = NoticeTone.Warn)"),
        )
        assertFalse(
            "AmountConfirmRow still prints the bare constant",
            body.contains("NoticeBanner(text = AmountConfirmQuestionFa"),
        )
        assertEquals(
            "the call site must pass the reading's witness state exactly once",
            1,
            countOf(screen, "witnessState = amount.witnessState"),
        )
    }

    /**
     * B-71 — the save gate in buildScanHeadline keeps the single-witness state inside
     * needsConfirmation alongside the two threshold states, and stays closed until the user confirms.
     */
    @Test
    fun buildScanHeadlineKeepsSingleInsideNeedsConfirmation() {
        val screen = codeOnly(sourceOf(SCAN_SCREEN))
        val headlineBody = bodyOfText(screen, "fun buildScanHeadline(")
        val marker = "needsConfirmation = ("
        assertTrue(
            "the needsConfirmation expression was not found in buildScanHeadline",
            headlineBody.contains(marker),
        )
        val expression = balancedFrom(headlineBody, marker, '(', ')')
        assertTrue(
            "the single-witness state was dropped from needsConfirmation",
            expression.contains("reading.witnessState == WitnessState.Single"),
        )
        assertTrue(
            "the needs-manual-confirm state was dropped from needsConfirmation",
            expression.contains("reading.witnessState == WitnessState.NeedsManualConfirm"),
        )
        assertTrue(
            "the dual-disagree state was dropped from needsConfirmation",
            expression.contains("reading.witnessState == WitnessState.DualDisagree"),
        )
        assertTrue(
            "the confirmation conjunct was dropped from needsConfirmation",
            headlineBody.contains("$expression && !amountConfirmed"),
        )
    }

    /** Balanced text from [marker] up to and including its matching [close] delimiter. */
    private fun balancedFrom(code: String, marker: String, open: Char, close: Char): String {
        val markerIndex = code.indexOf(marker)
        assertTrue("the marker this test slices on was not found: $marker", markerIndex >= 0)
        val openIndex = code.indexOf(open, markerIndex)
        assertTrue("no $open after $marker, so this slice would judge nothing", openIndex >= 0)
        var depth = 0
        var cursor = openIndex
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == open) {
                depth++
            } else if (char == close) {
                depth--
                if (depth == 0) {
                    return code.substring(markerIndex, cursor + 1)
                }
            }
            cursor++
        }
        throw AssertionError("the slice for $marker never closes, so it would judge nothing")
    }

    /** The body of the function whose declaration [signature] names, braces matched. */
    private fun bodyOfText(code: String, signature: String): String {
        val signatureIndex = code.indexOf(signature)
        assertTrue(
            "the signature this test slices on was not found: $signature",
            signatureIndex >= 0,
        )
        val open = code.indexOf('{', signatureIndex)
        assertTrue("no body opens after $signature", open >= 0)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') {
                depth++
            } else if (char == '}') {
                depth--
                if (depth == 0) {
                    return code.substring(open + 1, cursor)
                }
            }
            cursor++
        }
        throw AssertionError("the body of $signature never closes, so this slice would judge nothing")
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
     * reading nothing. Mirrors ScanWitnessUiGuardTest.sourceOf.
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
        const val SCAN_SCREEN = "ui/screens/ScanScreen.kt"
    }
}
