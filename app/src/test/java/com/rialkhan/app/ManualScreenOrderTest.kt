package com.rialkhan.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B-50: the manual screen's touch order, held as a fact about the source rather than about a run.
 *
 * The register asked for the entered number first and the keypad next, and for the order test itself
 * to go red when the Keypad is moved twice. This reads ManualInputScreen.kt and compares the line
 * numbers of the composables that decide what the reader meets first.
 *
 * It is a WIRING guard, and says so: it proves the order in the file, not that anyone saw it. The
 * JVM suite cannot press a phone. What it does catch is the regression that actually happened here --
 * the input field and the keypad sitting below the result card and both chip rows.
 */
class ManualScreenOrderTest {

    private val source: String by lazy {
        sourceOf("app/src/main/java/com/rialkhan/app/ui/screens/ManualInputScreen.kt")
    }

    /** The same house pattern CameraRangeTest uses: look in the likely roots, then give up loudly. */
    private fun sourceOf(relativePath: String): String {
        val direct = listOf(File(""), File("app"), File(".."), File("../app"), File("../../app"))
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
        val found = direct ?: throw AssertionError(
            "could not find $relativePath from ${File("").absolutePath}",
        )
        return found.readText()
    }

    private fun lineOf(anchor: String, occurrence: Int = 1): Int {
        var seen = 0
        source.lineSequence().forEachIndexed { i, line ->
            if (line.trim() == anchor) {
                seen += 1
                if (seen == occurrence) return i + 1
            }
        }
        throw AssertionError("no occurrence $occurrence of \"$anchor\" in ManualInputScreen.kt")
    }

    @Test
    fun theEnteredNumberIsReadBeforeTheKeypadIsUsed() {
        val display = lineOf("AmountFigure(")
        val input = lineOf("OutlinedTextField(")
        val keypad = lineOf("Keypad(")

        assertTrue(
            "the number you typed is printed at line $display, after the input field at $input",
            display < input,
        )
        assertTrue(
            "the input field sits at line $input but the keypad at $keypad; the register wants the " +
                "keypad directly under the number",
            input < keypad,
        )
    }

    @Test
    fun theKeypadIsNotPushedBelowTheResultCardAndTheChips() {
        val keypad = lineOf("Keypad(")
        val result = lineOf("FloatingFinancialIsland(")
        val grid = lineOf("BentoGridDashboard(")
        val chips = lineOf("QuickAmountRow(")

        assertTrue(
            "the keypad is at line $keypad, below the result card at $result: hunting for it after " +
                "every tap is the defect this row was raised for",
            keypad < result,
        )
        assertTrue(
            "the keypad is at line $keypad, below the tile grid at $grid",
            keypad < grid,
        )
        assertTrue(
            "the keypad is at line $keypad, below the quick-add chips at $chips",
            keypad < chips,
        )
    }

    @Test
    fun theResultCardIsNotMountedTwiceOnThisScreen() {
        val cards = source.lineSequence().count { it.trim().startsWith("PersianAmountCard(") }
        assertTrue(
            "the manual screen mounts $cards result cards; the register asks for one",
            cards == 0,
        )
        assertTrue(
            "and the island that replaces it is mounted exactly once",
            source.lineSequence().count { it.trim() == "FloatingFinancialIsland(" } == 1,
        )
    }

    @Test
    fun thePromptForAnEmptyAmountSurvives() {
        // The island hides itself when there is no result, so this prompt is the only thing that
        // tells a reader to type an amount. Removing it is silent: nothing would fail to compile.
        val guard = source.lineSequence().count { it.trim() == "if (conversionResult == null) {" }
        assertTrue(
            "the empty state lost its guard: the island renders nothing until an amount is typed",
            guard == 1,
        )
    }
}