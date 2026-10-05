package com.rialkhan.app.ui.components

import com.rialkhan.app.domain.money.InvoiceMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T-8 and T-10 — the invoice card's guard, and what the card prints when the guard accepts.
 *
 * The card wrapped [InvoiceMath.calculate] in `if (percentInRange && baseRial >= 0L)`, but the
 * engine also `require`s `baseRial <= MaxSupportedBaseRial` (10^18 Rial) and throws rather than
 * clamp. The manual keypad caps at 15 digits, so that ceiling looked unreachable — until a
 * zero-shortcut key is pressed twice on a long amount: the keys stop at `Long.MAX_VALUE`, not at
 * 10^18, and 19 digits is above the ceiling. The `IllegalArgumentException` was then thrown from
 * inside composition, which takes the app down.
 *
 * [invoiceTotalsOrNull] is that guard, extracted so this file can hold it against the engine.
 */
class InvoiceCeilingGuardTest {

    // ================================================================
    // T-8 — the ceiling.
    // ================================================================
    @Test
    fun theEngineReallyDoesThrowAboveTheCeiling() {
        // The reason the guard is load-bearing. If this ever stops throwing, the guard below is
        // over-defensive and this test is the note that says so.
        try {
            InvoiceMath.calculate(
                baseRial = InvoiceMath.MaxSupportedBaseRial + 10L,
                discountPercent = 0,
                applyVat = false,
            )
            fail("expected IllegalArgumentException above ${InvoiceMath.MaxSupportedBaseRial}")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("ceiling"))
        }
    }

    @Test
    fun aBaseAboveTheCeilingIsRejectedInsteadOfThrown() {
        val above = invoiceTotalsOrNull(
            baseRial = InvoiceMath.MaxSupportedBaseRial + 10L,
            discountPercent = 0,
            applyVat = false,
        )

        assertNull("a figure past the ceiling must yield no totals", above)
    }

    @Test
    fun theLargestAmountAZeroShortcutKeyCanTypeIsRejectedAndNotCrashed() {
        // Two presses of «+۱۵ صفر کادریلیون» land here: Long.MAX_VALUE is inside the engine's
        // `require(baseRial >= 0)` and outside its ceiling at the same time.
        val maxDigits = invoiceTotalsOrNull(
            baseRial = Long.MAX_VALUE,
            discountPercent = 10,
            applyVat = true,
        )

        assertNull(maxDigits)
    }

    @Test
    fun theCeilingItselfIsStillAccepted() {
        val atCeiling = invoiceTotalsOrNull(
            baseRial = InvoiceMath.MaxSupportedBaseRial,
            discountPercent = 0,
            applyVat = false,
        )

        assertNotNull("the boundary belongs to the accepted side", atCeiling)
        assertEquals(InvoiceMath.MaxSupportedBaseRial, atCeiling!!.finalRial)
    }

    @Test
    fun everyAmountTheKeypadCanTypeIsAccepted() {
        // MAX_DIGITS is 15 on the manual screen; the whole of that range must stay inside the guard.
        // Computed by hand: discount = 20 % of 999,999,999,999,999 = 200,000,000,000,000,
        // net = 799,999,999,999,999, vat = 10 % of the net = 80,000,000,000,000,
        // payable = 879,999,999,999,999.
        val fifteenDigits = 999_999_999_999_999L
        val totals = invoiceTotalsOrNull(
            baseRial = fifteenDigits,
            discountPercent = 20,
            applyVat = true,
        )

        assertNotNull(totals)
        assertEquals(200_000_000_000_000L, totals!!.discountRial)
        assertEquals(799_999_999_999_999L, totals.netAfterDiscountRial)
        assertEquals(80_000_000_000_000L, totals.vatRial)
        assertEquals(879_999_999_999_999L, totals.finalRial)
    }

    // ================================================================
    // The rest of the guard, unchanged.
    // ================================================================
    @Test
    fun aNegativeBaseIsRejected() {
        assertNull(invoiceTotalsOrNull(baseRial = -1L, discountPercent = 0, applyVat = false))
    }

    @Test
    fun anOutOfRangeDiscountIsRejectedAndNotClamped() {
        for (percent in listOf(-1, 101, 999)) {
            assertNull(
                "$percent must be refused rather than silently turned into a legal discount",
                invoiceTotalsOrNull(baseRial = 10_000L, discountPercent = percent, applyVat = false),
            )
        }
    }

    @Test
    fun aBlankDiscountFieldMeansNoDiscountAndStillProducesTotals() {
        // The card parses the field with `toIntOrNull() ?: 0`, so the empty field reaches the guard
        // as 0 and the base has to survive it untouched.
        val totals = invoiceTotalsOrNull(baseRial = 250_000L, discountPercent = 0, applyVat = false)

        assertNotNull(totals)
        assertEquals(250_000L, totals!!.finalRial)
    }

    // ================================================================
    // T-10 — what the switch being off is worth.
    // ================================================================
    @Test
    fun withTaxOffThePayableLineIsExactlyTheAmountTheUserTyped() {
        val typed = 12_500_000L
        val withoutTax = invoiceTotalsOrNull(
            baseRial = typed,
            discountPercent = 0,
            applyVat = false,
        )!!
        val withTax = invoiceTotalsOrNull(
            baseRial = typed,
            discountPercent = 0,
            applyVat = true,
        )!!

        assertEquals(typed, withoutTax.finalRial)
        assertEquals(typed + 1_250_000L, withTax.finalRial)
        assertTrue(
            "the default that was shipped asked for ten per cent more than the typed amount",
            withTax.finalRial > withoutTax.finalRial,
        )
    }

    @Test
    fun taxIsTakenOnTheDiscountedAmountNotTheBase() {
        val totals = invoiceTotalsOrNull(
            baseRial = 1_500_000L,
            discountPercent = 10,
            applyVat = true,
        )!!

        assertEquals(150_000L, totals.discountRial)
        assertEquals(135_000L, totals.vatRial)
        assertEquals(1_485_000L, totals.finalRial)
    }
}
