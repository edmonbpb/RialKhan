package com.rialkhan.app.ui.components

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-6 and T-27 — the strings a money figure is printed with, away from the screen.
 *
 * T-6: a five Rial amount has no whole Toman in it, and the history row built its hero out of
 * `item.tomanAmount` alone, so it read «۰ تومان» — the residue thrown away on screen even though
 * the engine already says «نیم تومان (پنج ریال)». The row now prints the same string the converter
 * card prints, which is [PersianNumberUtil.convertRialToToman]'s `formattedToman`; the assertions
 * below are what "the same string" has to mean for the two to be comparable at all.
 *
 * T-27: that same string carries a decimal point, and the engine writes it as an ASCII full stop.
 * Persian digits around a Latin separator read as a thousands mark, so «۰.۹ تومان» was on screen as
 * a sub-Toman amount that looks like a large round one. [persianDecimalDigits] swaps in the Persian
 * separator, U+066B («٫»), the same convention as the U+066A «٪» the invoice card already prints.
 */
class MoneyStringIntegrityTest {

    // ================================================================
    // T-27 — the separator.
    // ================================================================
    @Test
    fun theEngineWritesNineRialWithALatinFullStop() {
        // Documenting the hazard where it is created, so the next test cannot silently start
        // passing against a string the engine no longer produces.
        assertEquals("0.9", PersianNumberUtil.convertRialToToman(9L).formattedToman)
    }

    @Test
    fun nineRialIsPrintedWithThePersianDecimalSeparator() {
        val printed = persianDecimalDigits(PersianNumberUtil.convertRialToToman(9L).formattedToman)

        assertEquals(FA_ZERO + PERSIAN_DECIMAL + FA_NINE, printed)
        assertFalse(
            "a Latin full stop between Persian digits is the defect: $printed",
            printed.contains('.'),
        )
        assertTrue(printed.contains(PERSIAN_DECIMAL))
    }

    @Test
    fun thePlainPersianDigitsHelperStillLeavesTheLatinStopAndIsNotForDecimals() {
        // [persianDigits] is the right call for integers and the wrong one for a residue; this is
        // the pair the two call sites were mixed up with.
        val viaPlainHelper = persianDigits(PersianNumberUtil.convertRialToToman(5L).formattedToman)

        assertEquals(FA_ZERO + "." + FA_FIVE, viaPlainHelper)
        assertEquals(FA_ZERO + PERSIAN_DECIMAL + FA_FIVE, persianDecimalDigits(viaPlainHelper))
    }

    @Test
    fun aWholeTomanAmountGainsNoDecimalPointAndCarriesThePersianMark() {
        // The common case is unchanged in the one way that matters — no decimal point exists in the
        // string to replace — and B-16 is the reason the separator itself is now the Persian one.
        val result = PersianNumberUtil.convertRialToToman(10_000L)

        assertEquals("1,000", result.formattedToman)
        assertEquals(
            FA_ONE + '\u066C' + FA_ZERO + FA_ZERO + FA_ZERO,
            persianDecimalDigits(result.formattedToman),
        )
    }

    // ================================================================
    // T-6 — the residue the history row used to drop.
    // ================================================================
    @Test
    fun fiveRialHasNoWholeTomanAndMustNotBeShownAsZero() {
        val result = PersianNumberUtil.convertRialToToman(5L)

        assertEquals(0L, result.tomanAmount)
        assertEquals(5L, result.remainderRial)

        val hero = persianDecimalDigits(result.formattedToman)

        assertNotEquals(
            "«۰» is the string that lost the remainder",
            persianAmount(0L),
            hero,
        )
        assertEquals(FA_ZERO + PERSIAN_DECIMAL + FA_FIVE, hero)
    }

    @Test
    fun fiveRialIsTheHalfTomanPhraseTheEngineAlreadyOwns() {
        // The words line under the hero, and the export's «به حروف» column, both carry this string
        // unchanged; nothing new is spelled here.
        assertEquals(
            HALF_TOMAN_PHRASE,
            PersianNumberUtil.convertRialToToman(5L).tomanWords,
        )
        assertEquals(
            "نه و نیم تومان (نود و پنج ریال)",
            PersianNumberUtil.convertRialToToman(95L).tomanWords,
        )
    }

    @Test
    fun theFormulaTheHistoryRowUsedToUseStillLosesTheResidue() {
        // `formattedToman` (what the row prints now) against `formatWithCommas(tomanAmount)` (what it
        // printed before). They must differ wherever there is a residue, and must not differ
        // anywhere else, or the change would have moved figures that were already correct.
        for (rial in listOf(1L, 2L, 5L, 7L, 9L, 15L, 95L, 105L, 1_000_005L)) {
            val result = PersianNumberUtil.convertRialToToman(rial)
            val oldHero = persianAmount(result.tomanAmount)
            val newHero = persianDecimalDigits(result.formattedToman)

            assertNotEquals(
                "$rial Rial must not read as the bare whole-Toman figure $oldHero",
                oldHero,
                newHero,
            )
        }

        val exact = PersianNumberUtil.convertRialToToman(10_000L)
        assertEquals(
            "a whole Toman figure is the same string on both paths",
            persianAmount(exact.tomanAmount),
            persianDecimalDigits(exact.formattedToman),
        )
    }

    @Test
    fun theRemainderIsAlsoSpelledForTheTomanToggle() {
        // 1_000_005 Rial is 100_000 Toman and a half: the phrase, not a rounded figure.
        val words = PersianNumberUtil.convertRialToToman(1_000_005L).tomanWords

        assertTrue("got: $words", words.contains("نیم تومان"))
        assertFalse("a half Toman must never be printed as a whole one: $words", words.endsWith("تمام"))
    }

    private companion object {
        private const val FA_ONE = "۱"
        private const val FA_ZERO = "۰"
        private const val FA_FIVE = "۵"
        private const val FA_NINE = "۹"

        /** U+066B ARABIC DECIMAL SEPARATOR — the Persian decimal point. */
        private const val PERSIAN_DECIMAL = "٫"

        /** «نیم تومان (پنج ریال)», the engine's own half-Toman wording. */
        private const val HALF_TOMAN_PHRASE = "نیم تومان (پنج ریال)"
    }
}
