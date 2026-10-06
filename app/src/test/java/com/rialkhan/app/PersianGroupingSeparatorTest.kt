package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDecimalDigits
import com.rialkhan.app.ui.viewmodel.persianMoneyFa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * B-16 — the thousands mark of a number the user reads is the Persian one.
 *
 * `formatWithCommas` groups with an ASCII comma, and until this round the display path mapped only
 * the digits, so the history row printed «۱,۴۸۵,۰۰۰»: Persian digits around a Latin separator, which
 * T-27 already called a separator error on the one figure this app may not get wrong. These tests pin
 * the mark on the two screens' helpers and on the exported file, and pin the paste round trip — a
 * figure copied off the screen has to come back as the same amount, not as a truncated one.
 */
class PersianGroupingSeparatorTest {

    @Test
    fun screenFigureGroupsInThePersianMark() {
        assertEquals("۱٬۴۸۵٬۰۰۰", persianAmount(1_485_000L))
        assertEquals("۹۸٬۷۶۵٬۴۳۲٫۱", persianDecimalDigits(PersianNumberUtil.convertRialToToman(987_654_321L).formattedToman))
    }

    @Test
    fun noLatinCommaSurvivesInAShownFigure() {
        assertFalse(persianAmount(1_485_000L).contains(','))
        assertFalse(persianMoneyFa(1_485_000L).contains(','))
    }

    @Test
    fun exportedRowUsesTheSameMarkAsTheCard() {
        assertEquals("۱٬۴۸۵٬۰۰۰", persianMoneyFa(1_485_000L))
    }

    @Test
    fun aFigureCopiedOffTheScreenPastesBackToTheSameAmount() {
        val shown = persianAmount(14_850_000L)
        assertEquals(14_850_000L, PersianNumberUtil.parseAmount(shown))
        assertEquals(
            987_654_321L,
            PersianNumberUtil.parseAmount(
                persianDecimalDigits(PersianNumberUtil.convertRialToToman(987_654_321L).formattedToman),
            ),
        )
    }

    /** The machine string stays a machine string: the engine is not asked to speak Persian. */
    @Test
    fun engineStringsKeepTheAsciiGrouping() {
        assertEquals("1,485,000", PersianNumberUtil.formatWithCommas(1_485_000L))
        assertEquals("14,850,000", PersianNumberUtil.convertRialToToman(14_850_000L).formattedRial)
        assertEquals("1,485,000", PersianNumberUtil.convertRialToToman(14_850_000L).formattedToman)
    }
}
