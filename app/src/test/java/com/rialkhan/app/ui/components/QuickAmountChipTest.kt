package com.rialkhan.app.ui.components

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-7 — a chip's label and what the chip actually does.
 *
 * The chips shipped as `QuickAmount(labelFa = "+۱۰ هزار", rialDelta = 100_000L)`: two hand-written
 * facts about one amount, and the label named no unit. [MainViewModel.applyQuickAmount] always adds
 * Rial, so with the input toggle on «تومان» the field — which is then holding Toman — moved by
 * ۱۰,۰۰۰ under a label that said ۱۰۰ هزار. The user read one number and the digits moved by
 * another, which is the exact failure class this app was written against.
 *
 * The label is now *derived* from the delta and carries its unit. These tests read the label back
 * with a scale table written independently of the production code, so a label that drifts from its
 * number fails here rather than on the phone.
 */
class QuickAmountChipTest {

    // ================================================================
    // The label names its unit, and the unit is the unit the delta is in.
    // ================================================================
    @Test
    fun everyChipLabelEndsWithTheUnitItAdds() {
        for (chip in DefaultQuickAmounts) {
            assertTrue(
                "a unit-less chip is the defect: ${chip.labelFa}",
                chip.labelFa.endsWith(" $RIAL"),
            )
        }
    }

    @Test
    fun theDefaultChipsReadAsTheDocumentedAmounts() {
        val labels = DefaultQuickAmounts.map { it.labelFa }

        assertEquals(
            listOf(
                "+۱۰۰ هزار ریال",
                "+۱ میلیون ریال",
                "+۱۰ میلیون ریال",
                "+۱۰۰ میلیون ریال",
                "+۱ میلیارد ریال",
            ),
            labels,
        )
    }

    // ================================================================
    // The number inside the label is the number the chip adds.
    // ================================================================
    @Test
    fun everyLabelParsesBackToItsOwnRialDelta() {
        for (chip in DefaultQuickAmounts) {
            assertEquals(
                "label «${chip.labelFa}» does not describe ${chip.rialDelta} Rial",
                chip.rialDelta,
                parseRialFromLabel(chip.labelFa),
            )
        }
    }

    @Test
    fun theLabelStillDescribesRialOnTheTomanSetting() {
        // The money a chip adds must not change with the toggle; only the size of the step in the
        // field's own digits does. A label that quietly meant Toman on that setting is what shipped.
        val chip = QuickAmount(100_000L)

        assertEquals("+۱۰۰ هزار ریال", chip.labelFa)
        assertEquals(100_000L, chip.fieldDelta(isInputRial = true))
        assertEquals(10_000L, chip.fieldDelta(isInputRial = false))
        assertEquals(
            "a Toman step of 10,000 is the 100,000 Rial the label names",
            100_000L,
            chip.fieldDelta(isInputRial = false) * 10L,
        )
    }

    @Test
    fun theRialStepIsTheLabelledNumberExactly() {
        for (chip in DefaultQuickAmounts) {
            assertEquals(
                chip.rialDelta,
                chip.fieldDelta(isInputRial = true),
            )
            assertEquals(
                "the field step on the Rial setting must equal the number printed on the chip",
                parseRialFromLabel(chip.labelFa),
                chip.fieldDelta(isInputRial = true),
            )
        }
    }

    // ================================================================
    // The derivation itself, including the case with no scale word.
    // ================================================================
    @Test
    fun aDeltaWithNoScaleWordIsPrintedInFull() {
        // «+۵۰ صد ریال» would be a number stated in words that are not Persian; 250 has fewer than
        // three trailing zeros, so it keeps its digits and loses the scale word.
        assertEquals("+۲۵۰ ریال", quickAmountLabelFa(250L))
        assertEquals(250L, parseRialFromLabel(quickAmountLabelFa(250L)))
    }

    @Test
    fun onlyWholeTiersAreNamed() {
        // 150_000 has four trailing zeros. The chip takes the largest whole tier out of them and
        // leaves «۱۵۰» standing, because «۱۵ ده هزار» is not how the amount is read out loud. The
        // tier words themselves still come from the engine's table, so the chips beside the keypad
        // and the zero-shortcut keys cannot name the same tier differently.
        assertEquals("ده هزار", PersianNumberUtil.scaleWordFor(4))
        assertEquals("+۱۵۰ هزار ریال", quickAmountLabelFa(150_000L))
        assertEquals(150_000L, parseRialFromLabel(quickAmountLabelFa(150_000L)))

        // Six zeros are two whole tiers, not «۱۰۰۰ هزار».
        assertEquals("+۱ میلیون ریال", quickAmountLabelFa(1_000_000L))
        assertEquals(1_000_000L, parseRialFromLabel(quickAmountLabelFa(1_000_000L)))
    }

    @Test
    fun aNonPositiveDeltaDoesNotLoseItsUnit() {
        assertEquals("+$ZERO $RIAL", quickAmountLabelFa(0L))
    }

    /**
     * Reads a chip label back into Rial with a scale table written from the PRD's tier names, on
     * purpose independent of [PersianNumberUtil.scaleWordFor].
     */
    private fun parseRialFromLabel(label: String): Long {
        val withoutUnit = label.removePrefix("+").removeSuffix(" $RIAL").trim()
        val tokens = withoutUnit.split(" ")
        val mantissa = PersianNumberUtil.parseAmount(tokens.first())
            ?: throw AssertionError("no digits in chip label: $label")
        val factor = if (tokens.size == 1) 1L else SCALE_FACTORS[tokens.drop(1).joinToString(" ")]
            ?: throw AssertionError("unknown scale word in chip label: $label")
        return mantissa * factor
    }

    private companion object {
        private const val RIAL = "ریال"
        private const val ZERO = "۰"

        private val SCALE_FACTORS = mapOf(
            "هزار" to 1_000L,
            "ده هزار" to 10_000L,
            "صد هزار" to 100_000L,
            "میلیون" to 1_000_000L,
            "ده میلیون" to 10_000_000L,
            "صد میلیون" to 100_000_000L,
            "میلیارد" to 1_000_000_000L,
            "ده میلیارد" to 10_000_000_000L,
            "صد میلیارد" to 100_000_000_000L,
            "تریلیون" to 1_000_000_000_000L,
            "کادریلیون" to 1_000_000_000_000_000L,
        )
    }
}
