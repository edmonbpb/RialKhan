package com.rialkhan.app.domain.money

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * آزمون‌های واحد [InvoiceMath] — PRD.md §4.2 «کارت پیش‌فاکتور پیشرفته».
 *
 * همهٔ انتظارات این فایل دستی محاسبه شده‌اند (نه با فرمول کد تولید)، تا اگر روزی ترتیب
 * تخفیف و مالیات یا قاعدهٔ گرد کردن عوض شود، همین‌جا قرمز شود و نه در رابط کاربری.
 */
class InvoiceMathTest {

    // ================================================================
    // Worked example, computed by hand:
    //   base 1,500,000 Rial, discount 10 %, VAT 10 % on the discounted amount
    //   discount = 1,500,000 x 10 / 100            = 150,000 Rial
    //   net      = 1,500,000 - 150,000             = 1,350,000 Rial
    //   vat      = 1,350,000 x 10 / 100            = 135,000 Rial
    //   final    = 1,350,000 + 135,000             = 1,485,000 Rial  (= 148,500 Toman)
    // ================================================================
    @Test
    fun tenPercentDiscountThenVatOnOneAndHalfMillionRial() {
        val totals = InvoiceMath.calculate(
            baseRial = 1_500_000L,
            discountPercent = 10,
            applyVat = true,
        )

        assertEquals(1_500_000L, totals.baseRial)
        assertEquals(150_000L, totals.discountRial)
        assertEquals(1_350_000L, totals.netAfterDiscountRial)
        assertEquals(135_000L, totals.vatRial)
        assertEquals(1_485_000L, totals.finalRial)

        assertEquals(150_000L, totals.baseToman)
        assertEquals(15_000L, totals.discountToman)
        assertEquals(135_000L, totals.netAfterDiscountToman)
        assertEquals(13_500L, totals.vatToman)
        assertEquals(148_500L, totals.finalToman)
        assertEquals(0L, totals.finalRemainderRial)

        assertEquals(
            "1,485,000",
            PersianNumberUtil.formatWithCommas(totals.finalRial),
        )
    }

    @Test
    fun zeroDiscountKeepsTheBaseAmountIntact() {
        val totals = InvoiceMath.calculate(
            baseRial = 250_000L,
            discountPercent = 0,
            applyVat = false,
        )

        assertEquals(0L, totals.discountRial)
        assertEquals(250_000L, totals.netAfterDiscountRial)
        assertEquals(0L, totals.vatRial)
        assertEquals(250_000L, totals.finalRial)
        assertEquals(25_000L, totals.finalToman)
    }

    @Test
    fun hundredPercentDiscountCancelsBothTheNetAndTheTax() {
        val totals = InvoiceMath.calculate(
            baseRial = 780_000L,
            discountPercent = 100,
            applyVat = true,
        )

        assertEquals(780_000L, totals.discountRial)
        assertEquals(0L, totals.netAfterDiscountRial)
        // مبنای مالیات صفر است، پس مالیاتی هم اضافه نمی‌شود.
        assertEquals(0L, totals.vatRial)
        assertEquals(0L, totals.finalRial)
        assertEquals(0L, totals.finalToman)
    }

    @Test
    fun vatOnlyInvoiceChargesTaxOnTheFullBase() {
        val totals = InvoiceMath.calculate(
            baseRial = 1_250_000L,
            applyVat = true,
        )

        assertEquals(0L, totals.discountRial)
        assertEquals(1_250_000L, totals.netAfterDiscountRial)
        assertEquals(125_000L, totals.vatRial)
        assertEquals(1_375_000L, totals.finalRial)
        assertEquals(137_500L, totals.finalToman)
    }

    /** The order that Iranian VAT law fixes: tax on the discounted amount, never on the base. */
    @Test
    fun vatIsTakenOnTheDiscountedAmountNotOnTheBase() {
        val totals = InvoiceMath.calculate(
            baseRial = 1_000_000L,
            discountPercent = 20,
            applyVat = true,
        )

        assertEquals(200_000L, totals.discountRial)
        // 10 % of 800,000 (the net) — 100,000 would be the illegal "tax on the base" reading.
        assertEquals(80_000L, totals.vatRial)
        assertNotEquals(100_000L, totals.vatRial)
        assertEquals(880_000L, totals.finalRial)
        assertEquals(88_000L, totals.finalToman)
    }

    @Test
    fun customVatRateIsHonoured() {
        val totals = InvoiceMath.calculate(
            baseRial = 200_000L,
            discountPercent = 50,
            applyVat = true,
            vatRatePercent = 9,
        )

        assertEquals(100_000L, totals.discountRial)
        assertEquals(9_000L, totals.vatRial)
        assertEquals(109_000L, totals.finalRial)
        assertEquals(9, totals.vatRatePercent)
    }

    // ================================================================
    // Half-up rounding at the Rial level, hand computed
    // ================================================================
    @Test
    fun discountRoundsHalfUpAtTheRialLevel() {
        // 1,000,005 x 10 % = 100,000.5 Rial -> 100,001
        assertEquals(100_001L, InvoiceMath.roundHalfUpPercentOf(baseRial = 1_000_005L, percent = 10))
        // 1,000,004 x 10 % = 100,000.4 Rial -> 100,000
        assertEquals(100_000L, InvoiceMath.roundHalfUpPercentOf(baseRial = 1_000_004L, percent = 10))
        // 9 x 50 % = 4.5 Rial -> 5
        assertEquals(5L, InvoiceMath.roundHalfUpPercentOf(baseRial = 9L, percent = 50))
        // 4 x 50 % = 2.0 Rial -> 2, and an exact tenth needs no rounding at all
        assertEquals(2L, InvoiceMath.roundHalfUpPercentOf(baseRial = 4L, percent = 50))
        assertEquals(100_000L, InvoiceMath.roundHalfUpPercentOf(baseRial = 1_000_000L, percent = 10))
        // A full hundred percent is the amount itself, never one Rial more
        assertEquals(1_000_005L, InvoiceMath.roundHalfUpPercentOf(baseRial = 1_000_005L, percent = 100))
        assertEquals(0L, InvoiceMath.roundHalfUpPercentOf(baseRial = 9_223_372_036_854_775_807L, percent = 0))
    }

    @Test
    fun vatRoundsHalfUpAndTheInvoiceStillBalances() {
        val totals = InvoiceMath.calculate(
            baseRial = 1_000_005L,
            discountPercent = 10,
            applyVat = true,
        )

        assertEquals(100_001L, totals.discountRial)
        assertEquals(900_004L, totals.netAfterDiscountRial)
        // 900,004 x 10 % = 90,000.4 Rial -> 90,000
        assertEquals(90_000L, totals.vatRial)
        assertEquals(990_004L, totals.finalRial)
        assertEquals(1_000_005L - 100_001L + 90_000L, totals.finalRial)
    }

    @Test
    fun oddRialResidueSurvivesTheTomanView() {
        val totals = InvoiceMath.calculate(baseRial = 105L, applyVat = true)

        // 105 x 10 % = 10.5 Rial -> 11, so the payable total is 116 Rial.
        assertEquals(11L, totals.vatRial)
        assertEquals(116L, totals.finalRial)
        assertEquals(11L, totals.finalToman)
        assertEquals(6L, totals.finalRemainderRial)
        // The Toman view is a display half of the Rial figure, never a second, drifting number.
        assertEquals(totals.finalRial, totals.finalToman * 10L + totals.finalRemainderRial)
    }

    // ================================================================
    // The conservation invariant
    // ================================================================
    @Test
    fun conservationIdentityHoldsAcrossEveryCombination() {
        val bases = listOf(
            0L,
            1L,
            5L,
            9L,
            99L,
            105L,
            1_000_005L,
            1_485_000L,
            7_348_291_006L,
            999_999_999_999_999L,
            InvoiceMath.MaxSupportedBaseRial,
        )
        val percents = listOf(0, 1, 5, 9, 10, 15, 20, 33, 50, 75, 99, 100)

        bases.forEach { base ->
            percents.forEach { percent ->
                listOf(false, true).forEach { applyVat ->
                    val totals = InvoiceMath.calculate(
                        baseRial = base,
                        discountPercent = percent,
                        applyVat = applyVat,
                    )
                    val key = "base=$base percent=$percent vat=$applyVat"

                    assertEquals(key, base - totals.discountRial, totals.netAfterDiscountRial)
                    assertEquals(key, totals.netAfterDiscountRial + totals.vatRial, totals.finalRial)
                    assertEquals(key, base - totals.discountRial + totals.vatRial, totals.finalRial)
                    assertTrue(key, totals.discountRial in 0L..base)
                    assertTrue(key, totals.vatRial in 0L..totals.netAfterDiscountRial)
                    assertEquals(key, totals.finalRial / 10L, totals.finalToman)
                    assertEquals(key, totals.finalRial % 10L, totals.finalRemainderRial)
                }
            }
        }
    }

    // ================================================================
    // Guards: rejected, not clamped
    // ================================================================
    @Test
    fun percentAboveOneHundredIsRejectedNotClamped() {
        assertPercentRejected(discountPercent = 101)
        assertPercentRejected(discountPercent = 1_000)
    }

    @Test
    fun negativeDiscountPercentIsRejectedNotClamped() {
        assertPercentRejected(discountPercent = -1)
        assertPercentRejected(discountPercent = -100)
    }

    private fun assertPercentRejected(discountPercent: Int) {
        try {
            InvoiceMath.calculate(
                baseRial = 1_500_000L,
                discountPercent = discountPercent,
                applyVat = true,
            )
            fail("Percent $discountPercent outside 0..100 must be rejected, not clamped")
        } catch (e: IllegalArgumentException) {
            assertTrue(
                "the message must name the offending field: ${e.message}",
                e.message?.contains("discount percent") == true,
            )
        }
    }

    @Test
    fun vatRateOutsideItsRangeIsRejected() {
        try {
            InvoiceMath.calculate(baseRial = 500_000L, applyVat = true, vatRatePercent = 101)
            fail("VAT rate above 100 must be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("vat percent") == true)
        }
    }

    @Test
    fun negativeBaseIsRejected() {
        try {
            InvoiceMath.calculate(baseRial = -10L, applyVat = true)
            fail("A negative base amount must be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("non-negative") == true)
        }
    }

    @Test
    fun baseAboveTheSupportedCeilingIsRejected() {
        try {
            InvoiceMath.calculate(baseRial = InvoiceMath.MaxSupportedBaseRial + 1L, applyVat = false)
            fail("A base beyond the documented ceiling must be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("ceiling") == true)
        }
    }

    @Test
    fun percentHelperRefusesNegativeAmountsToo() {
        try {
            InvoiceMath.roundHalfUpPercentOf(baseRial = -1L, percent = 10)
            fail("A negative amount must be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("non-negative") == true)
        }
    }

    // ================================================================
    // Unit pairing of the «۱ میلیون تومان» Bento tile (PRD.md §4.2).
    // The tile is labelled in Toman but the app's internal unit is Rial, so the value it must
    // carry is the label multiplied by ten. The mis-scaled reading is asserted as the wrong one.
    // ================================================================
    @Test
    fun oneMillionTomanTileCarriesTenMillionRial() {
        val labelToman = 1_000_000L
        val tileRial = labelToman * 10L
        assertEquals(10_000_000L, tileRial)

        val shown = PersianNumberUtil.convertRialToToman(tileRial)
        assertEquals(1_000_000L, shown.tomanAmount)
        assertEquals("1,000,000", shown.formattedToman)
        assertEquals("10,000,000", shown.formattedRial)
        assertEquals("یک میلیون تومان تمام", shown.tomanWords)

        // Carrying the label number itself (1,000,000 Rial) would be the 10x bug this app exists
        // to prevent: it reads out as «یکصد هزار تومان», a tenth of the quoted amount.
        val misScaled = PersianNumberUtil.convertRialToToman(labelToman)
        assertEquals(100_000L, misScaled.tomanAmount)
        assertNotEquals("یکصد هزار تومان تمام", shown.tomanWords)

        assertEquals(1_000_000L, InvoiceMath.calculate(baseRial = tileRial, applyVat = false).baseToman)
    }

    /** Every other documented tile follows the same label × 10 rule. */
    @Test
    fun quickAmountTilesFollowTheTomanToRialDirection() {
        val tiles = listOf(
            "۵۰ هزار تومان" to 50_000L,
            "۱۰۰ هزار تومان" to 100_000L,
            "۱ میلیون تومان" to 1_000_000L,
            "۱۰ میلیون تومان" to 10_000_000L,
        )
        val expectedRial = listOf(500_000L, 1_000_000L, 10_000_000L, 100_000_000L)

        tiles.forEachIndexed { index, (_, toman) ->
            val rial = toman * 10L
            assertEquals(expectedRial[index], rial)
            assertEquals(toman, PersianNumberUtil.convertRialToToman(rial).tomanAmount)
        }
    }
}
