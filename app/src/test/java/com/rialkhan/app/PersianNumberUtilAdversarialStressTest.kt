package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * آزمون‌های چالشی و اعتبارسنجی تجربی (Empirical Adversarial Stress Suite)
 * تهیه شده توسط M2 Challenger جهت به چالش کشیدن تمام ابعاد محاسباتی، مقیاس‌های کلان،
 * باقیمانده‌های فرد و نیم‌تومان و نرمال‌سازی ارقام مختلط.
 */
class PersianNumberUtilAdversarialStressTest {

    // =========================================================================
    // Challenge 1: Extreme Boundary Conditions (0 to 1 Quintillion & Long.MAX)
    // =========================================================================

    @Test
    fun challenge01_boundaryZero() {
        val res = PersianNumberUtil.convertRialToToman(0L)
        assertEquals(0L, res.rialAmount)
        assertEquals(0L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("0", res.formattedRial)
        assertEquals("0", res.formattedToman)
        assertEquals("صفر ریال تمام", res.rialWords)
        assertEquals("صفر تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge02_boundaryFive() {
        val res = PersianNumberUtil.convertRialToToman(5L)
        assertEquals(5L, res.rialAmount)
        assertEquals(0L, res.tomanAmount)
        assertEquals(5L, res.remainderRial)
        assertEquals("5", res.formattedRial)
        assertEquals("0.5", res.formattedToman)
        assertEquals("پنج ریال تمام", res.rialWords)
        assertEquals("نیم تومان (پنج ریال)", res.tomanWords)
    }

    @Test
    fun challenge03_boundaryTen() {
        val res = PersianNumberUtil.convertRialToToman(10L)
        assertEquals(10L, res.rialAmount)
        assertEquals(1L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("10", res.formattedRial)
        assertEquals("1", res.formattedToman)
        assertEquals("ده ریال تمام", res.rialWords)
        assertEquals("یک تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge04_boundaryNinetyFive() {
        val res = PersianNumberUtil.convertRialToToman(95L)
        assertEquals(95L, res.rialAmount)
        assertEquals(9L, res.tomanAmount)
        assertEquals(5L, res.remainderRial)
        assertEquals("95", res.formattedRial)
        assertEquals("9.5", res.formattedToman)
        assertEquals("نود و پنج ریال تمام", res.rialWords)
        assertEquals("نه و نیم تومان (نود و پنج ریال)", res.tomanWords)
    }

    @Test
    fun challenge05_boundaryOneHundred() {
        val res = PersianNumberUtil.convertRialToToman(100L)
        assertEquals(100L, res.rialAmount)
        assertEquals(10L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("100", res.formattedRial)
        assertEquals("10", res.formattedToman)
        assertEquals("یکصد ریال تمام", res.rialWords)
        assertEquals("ده تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge06_boundaryOneThousand() {
        val res = PersianNumberUtil.convertRialToToman(1000L)
        assertEquals(1000L, res.rialAmount)
        assertEquals(100L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("1,000", res.formattedRial)
        assertEquals("100", res.formattedToman)
        assertEquals("یک هزار ریال تمام", res.rialWords)
        assertEquals("یکصد تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge07_boundaryOneBillion() {
        val res = PersianNumberUtil.convertRialToToman(1_000_000_000L)
        assertEquals(1_000_000_000L, res.rialAmount)
        assertEquals(100_000_000L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("1,000,000,000", res.formattedRial)
        assertEquals("100,000,000", res.formattedToman)
        assertEquals("یک میلیارد ریال تمام", res.rialWords)
        assertEquals("یکصد میلیون تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge08_boundaryTwelvePointFiveBillion() {
        val res = PersianNumberUtil.convertRialToToman(12_500_000_000L)
        assertEquals(12_500_000_000L, res.rialAmount)
        assertEquals(1_250_000_000L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("12,500,000,000", res.formattedRial)
        assertEquals("1,250,000,000", res.formattedToman)
        assertEquals("دوازده میلیارد و پانصد میلیون ریال تمام", res.rialWords)
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge09_boundaryOneTrillion() {
        val res = PersianNumberUtil.convertRialToToman(1_000_000_000_000L)
        assertEquals(1_000_000_000_000L, res.rialAmount)
        assertEquals(100_000_000_000L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("1,000,000,000,000", res.formattedRial)
        assertEquals("100,000,000,000", res.formattedToman)
        assertEquals("یک تریلیون ریال تمام", res.rialWords)
        assertEquals("یکصد میلیارد تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge10_boundaryOneQuadrillion() {
        val res = PersianNumberUtil.convertRialToToman(1_000_000_000_000_000L)
        assertEquals(1_000_000_000_000_000L, res.rialAmount)
        assertEquals(100_000_000_000_000L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("1,000,000,000,000,000", res.formattedRial)
        assertEquals("100,000,000,000,000", res.formattedToman)
        assertEquals("یک کادریلیون ریال تمام", res.rialWords)
        assertEquals("یکصد تریلیون تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge11_boundaryOneQuintillion() {
        val res = PersianNumberUtil.convertRialToToman(1_000_000_000_000_000_000L)
        assertEquals(1_000_000_000_000_000_000L, res.rialAmount)
        assertEquals(100_000_000_000_000_000L, res.tomanAmount)
        assertEquals(0L, res.remainderRial)
        assertEquals("1,000,000,000,000,000,000", res.formattedRial)
        assertEquals("100,000,000,000,000,000", res.formattedToman)
        assertEquals("یک کوینتیلیون ریال تمام", res.rialWords)
        assertEquals("یکصد کادریلیون تومان تمام", res.tomanWords)
    }

    @Test
    fun challenge12_boundaryLongMax() {
        val maxVal = Long.MAX_VALUE // 9,223,372,036,854,775,807L
        val res = PersianNumberUtil.convertRialToToman(maxVal)
        assertEquals(maxVal, res.rialAmount)
        assertEquals(922_337_203_685_477_580L, res.tomanAmount)
        assertEquals(7L, res.remainderRial)
        assertEquals("9,223,372,036,854,775,807", res.formattedRial)
        assertTrue(res.tomanWords.contains("کادریلیون"))
        assertTrue(res.rialWords.contains("کوینتیلیون"))
        assertTrue(res.tomanWords.endsWith("هفت ریال"))
    }

    // =========================================================================
    // Challenge 2: Half-Toman & Odd Remainders Formatting Verification
    // =========================================================================

    @Test
    fun challenge13_halfTomanFormattingExhaustive() {
        // 5 Rials
        val r5 = PersianNumberUtil.convertRialToToman(5L)
        assertEquals("نیم تومان (پنج ریال)", r5.tomanWords)
        assertEquals("0.5", r5.formattedToman)

        // 15 Rials
        val r15 = PersianNumberUtil.convertRialToToman(15L)
        assertEquals("یک و نیم تومان (پانزده ریال)", r15.tomanWords)
        assertEquals("1.5", r15.formattedToman)

        // 25 Rials
        val r25 = PersianNumberUtil.convertRialToToman(25L)
        assertEquals("دو و نیم تومان (بیست و پنج ریال)", r25.tomanWords)
        assertEquals("2.5", r25.formattedToman)

        // 95 Rials
        val r95 = PersianNumberUtil.convertRialToToman(95L)
        assertEquals("نه و نیم تومان (نود و پنج ریال)", r95.tomanWords)
        assertEquals("9.5", r95.formattedToman)

        // 105 Rials
        val r105 = PersianNumberUtil.convertRialToToman(105L)
        assertEquals("ده و نیم تومان (یکصد و پنج ریال)", r105.tomanWords)
        assertEquals("10.5", r105.formattedToman)

        // 115 Rials
        val r115 = PersianNumberUtil.convertRialToToman(115L)
        assertEquals("یازده و نیم تومان (یکصد و پانزده ریال)", r115.tomanWords)
        assertEquals("11.5", r115.formattedToman)

        // 125 Rials
        val r125 = PersianNumberUtil.convertRialToToman(125L)
        assertEquals("دوازده و نیم تومان (یکصد و بیست و پنج ریال)", r125.tomanWords)
        assertEquals("12.5", r125.formattedToman)

        // 1,005 Rials
        val r1005 = PersianNumberUtil.convertRialToToman(1005L)
        assertEquals("یکصد و نیم تومان (یک هزار و پنج ریال)", r1005.tomanWords)
        assertEquals("100.5", r1005.formattedToman)

        // 10,005 Rials
        val r10005 = PersianNumberUtil.convertRialToToman(10005L)
        assertEquals("یک هزار و نیم تومان (ده هزار و پنج ریال)", r10005.tomanWords)
        assertEquals("1,000.5", r10005.formattedToman)
    }

    @Test
    fun challenge14_arbitraryOddRemainders() {
        // 1 Rial
        val r1 = PersianNumberUtil.convertRialToToman(1L)
        assertEquals("یک ریال", r1.tomanWords)
        assertEquals("0.1", r1.formattedToman)

        // 3 Rials
        val r3 = PersianNumberUtil.convertRialToToman(3L)
        assertEquals("سه ریال", r3.tomanWords)
        assertEquals("0.3", r3.formattedToman)

        // 7 Rials
        val r7 = PersianNumberUtil.convertRialToToman(7L)
        assertEquals("هفت ریال", r7.tomanWords)
        assertEquals("0.7", r7.formattedToman)

        // 9 Rials
        val r9 = PersianNumberUtil.convertRialToToman(9L)
        assertEquals("نه ریال", r9.tomanWords)
        assertEquals("0.9", r9.formattedToman)

        // 11 Rials
        val r11 = PersianNumberUtil.convertRialToToman(11L)
        assertEquals("یک تومان و یک ریال", r11.tomanWords)
        assertEquals("1.1", r11.formattedToman)

        // 13 Rials
        val r13 = PersianNumberUtil.convertRialToToman(13L)
        assertEquals("یک تومان و سه ریال", r13.tomanWords)
        assertEquals("1.3", r13.formattedToman)

        // 17 Rials
        val r17 = PersianNumberUtil.convertRialToToman(17L)
        assertEquals("یک تومان و هفت ریال", r17.tomanWords)
        assertEquals("1.7", r17.formattedToman)

        // 19 Rials
        val r19 = PersianNumberUtil.convertRialToToman(19L)
        assertEquals("یک تومان و نه ریال", r19.tomanWords)
        assertEquals("1.9", r19.formattedToman)

        // 91 Rials
        val r91 = PersianNumberUtil.convertRialToToman(91L)
        assertEquals("نه تومان و یک ریال", r91.tomanWords)
        assertEquals("9.1", r91.formattedToman)

        // 99 Rials
        val r99 = PersianNumberUtil.convertRialToToman(99L)
        assertEquals("نه تومان و نه ریال", r99.tomanWords)
        assertEquals("9.9", r99.formattedToman)

        // 123 Rials
        val r123 = PersianNumberUtil.convertRialToToman(123L)
        assertEquals("دوازده تومان و سه ریال", r123.tomanWords)
        assertEquals("12.3", r123.formattedToman)
    }

    // =========================================================================
    // Challenge 3: Digit Normalization Across Mixed Persian, Arabic, and Latin
    // =========================================================================

    @Test
    fun challenge15_digitNormalizationMixedPersianArabicLatin() {
        val persian = "۱۲۳"
        val arabic = "١٢٣"
        val latin = "123"

        // Single set conversions
        assertEquals("123", PersianNumberUtil.toEnglishDigits(persian))
        assertEquals("123", PersianNumberUtil.toEnglishDigits(arabic))
        assertEquals("123", PersianNumberUtil.toEnglishDigits(latin))

        assertEquals("۱۲۳", PersianNumberUtil.toPersianDigits(latin))
        assertEquals("۱۲۳", PersianNumberUtil.toPersianDigits(arabic))
        assertEquals("۱۲۳", PersianNumberUtil.toPersianDigits(persian))

        // Interleaved mixed numerals
        val mixedTriple = "۱۲۳-١٢٣-123"
        assertEquals("123-123-123", PersianNumberUtil.toEnglishDigits(mixedTriple))
        assertEquals("۱۲۳-۱۲۳-۱۲۳", PersianNumberUtil.toPersianDigits(mixedTriple))

        // Multi-script complex string
        val complexInput = "مبلغ: ۱۲۳٬٤٥٦٬789 ریال"
        val englishNormalized = PersianNumberUtil.toEnglishDigits(complexInput)
        assertTrue(englishNormalized.contains("123"))
        assertTrue(englishNormalized.contains("456"))
        assertTrue(englishNormalized.contains("789"))
    }

    @Test
    fun challenge16_parsingMixedNumeralsAndCurrencies() {
        // Mixed Persian, Arabic, Latin with thousands separators
        val inputMixed = "۱۲۳,٤٥٦,789 ریال"
        val parsed = PersianNumberUtil.parseAmount(inputMixed)
        assertNotNull(parsed)
        assertEquals(123456789L, parsed)

        // Arabic comma separator
        val arabicCommaInput = "١٢،٥٠٠،٠٠٠ تومان"
        val parsedArabic = PersianNumberUtil.parseAmount(arabicCommaInput)
        assertNotNull(parsedArabic)
        assertEquals(12500000L, parsedArabic)

        // Non-breaking space, English labels
        val nbspInput = "1\u00A0000\u00A0000 IRR"
        val parsedNbsp = PersianNumberUtil.parseAmount(nbspInput)
        assertNotNull(parsedNbsp)
        assertEquals(1000000L, parsedNbsp)

        // Zero-width non-joiner
        val zwnjInput = "۵۰\u200C۰۰۰ Rls"
        val parsedZwnj = PersianNumberUtil.parseAmount(zwnjInput)
        assertNotNull(parsedZwnj)
        assertEquals(50000L, parsedZwnj)
    }

    @Test
    fun challenge17_parseAmountRobustnessAndInvalidInputs() {
        assertNull(PersianNumberUtil.parseAmount(""))
        assertNull(PersianNumberUtil.parseAmount("   "))
        assertNull(PersianNumberUtil.parseAmount("فقط متن بدون رقم"))
        assertNull(PersianNumberUtil.parseAmount("-"))
        assertNull(PersianNumberUtil.parseAmount("--"))

        // Overflow protection beyond 64-bit Long
        val overflowNum = "99999999999999999999999999999999"
        val overflowParsed = PersianNumberUtil.parseAmount(overflowNum)
        assertNull("Numbers exceeding Long.MAX_VALUE should gracefully return null without crash", overflowParsed)
    }

    @Test
    fun challenge18_negativeInputEnforcement() {
        try {
            PersianNumberUtil.convertRialToToman(-1L)
            fail("Negative amount should be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("non-negative") == true)
        }

        try {
            PersianNumberUtil.convertRialToToman(-95L)
            fail("Negative amount should be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("non-negative") == true)
        }
    }
}
