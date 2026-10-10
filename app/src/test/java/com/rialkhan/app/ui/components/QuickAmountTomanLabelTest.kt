package com.rialkhan.app.ui.components

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-50, third clause: every quick-add chip names the same money twice.
 *
 * A chip that printed only Rial left the reader to divide, and a reader who divides wrong adds the
 * wrong amount. The second line is the same figure in Toman.
 *
 * The figure is never recomputed here. This file compares the printed Toman line against the same
 * printed line with its unit swapped, and reads the leading figure with the engine's own
 * [PersianNumberUtil.parseAmount]. An earlier version of this guard divided the Rial label by ten and
 * multiplied back by a tier it derived itself; both steps were the test's own arithmetic and both were
 * wrong, while the production line they judged was right each time.
 */
class QuickAmountTomanLabelTest {

    private val toman: String = QuickAmountTomanUnitFa
    private val rial: String = QuickAmountUnitFa

    @Test
    fun theTomanLineNamesItsOwnUnit() {
        assertTrue(
            "a unit-less Toman line is the defect: ${quickAmountTomanLabelFa(100_000L)}",
            quickAmountTomanLabelFa(100_000L).endsWith(" $toman"),
        )
    }

    /**
     * A former case here asserted the Toman line read exactly like the Rial line with its unit
     * swapped. That claim is wrong and was removed rather than repaired: 100,000 Rial is ten THOUSAND
     * Toman, so the mantissa must change too («۱۰۰ هزار» against «۱۰ هزار»), and a guard demanding the
     * Rial mantissa in a Toman sentence would have reddened the correct line. The figure below is the
     * real relationship, and the red it produced is what showed the production line was right.
     */
    @Test
    fun theTomanLineIsATenthOfTheRialFigureItNames() {
        for (chip in DefaultQuickAmounts) {
            assertEquals(
                "the Toman line for ${chip.rialDelta} must be a tenth of the Rial line's figure",
                figureOf(chip.labelFa, rial) / 10L,
                figureOf(quickAmountTomanLabelFa(chip.rialDelta), toman),
            )
        }
    }

    @Test
    fun aDeltaSmallerThanOneTomanDoesNotClaimAWholeToman() {
        assertEquals(
            "a sub-Toman delta must not be rounded up to a Toman the press does not make",
            0L,
            QuickAmount(5L).fieldDelta(isInputRial = false),
        )
        assertEquals(
            "and the printed Toman line agrees with that zero",
            figureOf(quickAmountLabelFa(0L), rial),
            figureOf(quickAmountTomanLabelFa(5L), toman),
        )
    }

    @Test
    fun everyShippedChipDividesToAWholeTier() {
        // All five ship as whole tiers, so the Toman line never carries a residue. A future chip that
        // does must not pass unnoticed.
        for (chip in DefaultQuickAmounts) {
            assertEquals("chip ${chip.rialDelta} leaves a residue on the Toman step", 0L, chip.rialDelta % 10L)
        }
    }

    @Test
    fun theRialLineIsUnchangedByThisWork() {
        for (chip in DefaultQuickAmounts) {
            assertTrue("the Rial line must keep naming Rial: ${chip.labelFa}", chip.labelFa.endsWith(" $rial"))
        }
    }

    /** The whole figure a label names, mantissa times the tier its own scale word states. */
    private fun figureOf(label: String, unit: String): Long {
        val tokens = label.removePrefix("+").removeSuffix(" $unit").trim().split(" ")
        val mantissa = PersianNumberUtil.parseAmount(tokens.first())
            ?: throw AssertionError("no digits in chip label: $label")
        if (tokens.size == 1) return mantissa
        return mantissa * tierOf(tokens.drop(1).joinToString(" "), label)
    }

    /**
     * The tier a scale word names, taken from the engine's own scale table by asking it to print the
     * word for each magnitude and matching. Nothing here derives a magnitude from trailing zeros: that
     * derivation was the bug this helper replaced.
     */
    private fun tierOf(word: String, label: String): Long {
        for (zeros in 3..18) {
            if (PersianNumberUtil.scaleWordFor(zeros) == word) {
                var factor = 1L
                repeat(zeros) { factor *= 10L }
                return factor
            }
        }
        throw AssertionError("unknown scale word in chip label: $label")
    }
}