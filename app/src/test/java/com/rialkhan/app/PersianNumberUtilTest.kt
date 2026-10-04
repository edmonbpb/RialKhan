package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * آزمون‌های واحد جامع هسته محاسبات مالی ریال‌خوان
 * پوشش ۱۰۰٪ ماتریس ۱۶ بردار آزمون TEST_PLAN.md §1، TEST_INFRA.md و کلیه سناریوهای لبه و مقیاس‌های کلان.
 */
class PersianNumberUtilTest {

    // ==========================================
    // 16 Official Mathematical Test Vectors
    // ==========================================

    @Test
    fun testVector01_zeroBoundary() {
        val result = PersianNumberUtil.convertRialToToman(0L)
        assertEquals(0L, result.rialAmount)
        assertEquals(0L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("صفر تومان تمام", result.tomanWords)
        assertEquals("صفر ریال تمام", result.rialWords)
        assertEquals("0", result.formattedToman)
        assertEquals("0", result.formattedRial)
    }

    @Test
    fun testVector02_subTomanHalf() {
        val result = PersianNumberUtil.convertRialToToman(5L)
        assertEquals(5L, result.rialAmount)
        assertEquals(0L, result.tomanAmount)
        assertEquals(5L, result.remainderRial)
        assertEquals("نیم تومان (پنج ریال)", result.tomanWords)
        assertEquals("پنج ریال تمام", result.rialWords)
        assertEquals("0.5", result.formattedToman)
        assertEquals("5", result.formattedRial)
    }

    @Test
    fun testVector03_subTomanOdd() {
        val result = PersianNumberUtil.convertRialToToman(7L)
        assertEquals(7L, result.rialAmount)
        assertEquals(0L, result.tomanAmount)
        assertEquals(7L, result.remainderRial)
        assertEquals("هفت ریال", result.tomanWords)
        assertEquals("هفت ریال تمام", result.rialWords)
        assertEquals("0.7", result.formattedToman)
        assertEquals("7", result.formattedRial)
    }

    @Test
    fun testVector04_minimumOfficialUnit() {
        val result = PersianNumberUtil.convertRialToToman(10L)
        assertEquals(10L, result.rialAmount)
        assertEquals(1L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک تومان تمام", result.tomanWords)
        assertEquals("ده ریال تمام", result.rialWords)
        assertEquals("1", result.formattedToman)
        assertEquals("10", result.formattedRial)
    }

    @Test
    fun testVector05_integerWithHalfRemainder() {
        val result = PersianNumberUtil.convertRialToToman(95L)
        assertEquals(95L, result.rialAmount)
        assertEquals(9L, result.tomanAmount)
        assertEquals(5L, result.remainderRial)
        assertEquals("نه و نیم تومان (نود و پنج ریال)", result.tomanWords)
        assertEquals("نود و پنج ریال تمام", result.rialWords)
        assertEquals("9.5", result.formattedToman)
        assertEquals("95", result.formattedRial)
    }

    @Test
    fun testVector06_integerWithArbitraryOddRemainder() {
        val result = PersianNumberUtil.convertRialToToman(123L)
        assertEquals(123L, result.rialAmount)
        assertEquals(12L, result.tomanAmount)
        assertEquals(3L, result.remainderRial)
        assertEquals("دوازده تومان و سه ریال", result.tomanWords)
        assertEquals("یکصد و بیست و سه ریال تمام", result.rialWords)
        assertEquals("12.3", result.formattedToman)
        assertEquals("123", result.formattedRial)
    }

    @Test
    fun testVector07_oneThousandRialsToOneHundredToman() {
        val result = PersianNumberUtil.convertRialToToman(1000L)
        assertEquals(1000L, result.rialAmount)
        assertEquals(100L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد تومان تمام", result.tomanWords)
        assertEquals("100", result.formattedToman)
        assertEquals("1,000", result.formattedRial)
    }

    @Test
    fun testVector08_tenThousandRialsToOneThousandToman() {
        val result = PersianNumberUtil.convertRialToToman(10000L)
        assertEquals(10000L, result.rialAmount)
        assertEquals(1000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک هزار تومان تمام", result.tomanWords)
        assertEquals("1,000", result.formattedToman)
        assertEquals("10,000", result.formattedRial)
    }

    @Test
    fun testVector09_banknote50k() {
        val result = PersianNumberUtil.convertRialToToman(50000L)
        assertEquals(50000L, result.rialAmount)
        assertEquals(5000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("پنج هزار تومان تمام", result.tomanWords)
        assertEquals("پنجاه هزار ریال تمام", result.rialWords)
        assertEquals("5,000", result.formattedToman)
        assertEquals("50,000", result.formattedRial)
    }

    @Test
    fun testVector10_posMicroTransaction1M() {
        val result = PersianNumberUtil.convertRialToToman(1000000L)
        assertEquals(1000000L, result.rialAmount)
        assertEquals(100000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد هزار تومان تمام", result.tomanWords)
        assertEquals("یک میلیون ریال تمام", result.rialWords)
        assertEquals("100,000", result.formattedToman)
        assertEquals("1,000,000", result.formattedRial)
    }

    @Test
    fun testVector11_supermarketReceipt15M() {
        val result = PersianNumberUtil.convertRialToToman(15000000L)
        assertEquals(15000000L, result.rialAmount)
        assertEquals(1500000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک میلیون و پانصد هزار تومان تمام", result.tomanWords)
        assertEquals("پانزده میلیون ریال تمام", result.rialWords)
        assertEquals("1,500,000", result.formattedToman)
        assertEquals("15,000,000", result.formattedRial)
    }

    @Test
    fun testVector12_satnaCeiling1B() {
        val result = PersianNumberUtil.convertRialToToman(1000000000L)
        assertEquals(1000000000L, result.rialAmount)
        assertEquals(100000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد میلیون تومان تمام", result.tomanWords)
        assertEquals("یک میلیارد ریال تمام", result.rialWords)
        assertEquals("100,000,000", result.formattedToman)
        assertEquals("1,000,000,000", result.formattedRial)
    }

    @Test
    fun testVector13_realEstate12_5B() {
        val result = PersianNumberUtil.convertRialToToman(12500000000L)
        assertEquals(12500000000L, result.rialAmount)
        assertEquals(1250000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", result.tomanWords)
        assertEquals("دوازده میلیارد و پانصد میلیون ریال تمام", result.rialWords)
        assertEquals("1,250,000,000", result.formattedToman)
        assertEquals("12,500,000,000", result.formattedRial)
    }

    @Test
    fun testVector14_commercialDocument1T() {
        val result = PersianNumberUtil.convertRialToToman(1000000000000L)
        assertEquals(1000000000000L, result.rialAmount)
        assertEquals(100000000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد میلیارد تومان تمام", result.tomanWords)
        assertEquals("یک تریلیون ریال تمام", result.rialWords)
        assertEquals("100,000,000,000", result.formattedToman)
        assertEquals("1,000,000,000,000", result.formattedRial)
    }

    @Test
    fun testVector15_oneQuadrillionRialsToOneHundredTrillionToman() {
        val result = PersianNumberUtil.convertRialToToman(1000000000000000L)
        assertEquals(1000000000000000L, result.rialAmount)
        assertEquals(100000000000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد تریلیون تومان تمام", result.tomanWords)
        assertEquals("یک کادریلیون ریال تمام", result.rialWords)
        assertEquals("100,000,000,000,000", result.formattedToman)
        assertEquals("1,000,000,000,000,000", result.formattedRial)
    }

    @Test
    fun testVector16_oneQuintillionRialsToOneHundredQuadrillionToman() {
        val result = PersianNumberUtil.convertRialToToman(1000000000000000000L)
        assertEquals(1000000000000000000L, result.rialAmount)
        assertEquals(100000000000000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یکصد کادریلیون تومان تمام", result.tomanWords)
        assertEquals("یک کوینتیلیون ریال تمام", result.rialWords)
        assertEquals("100,000,000,000,000,000", result.formattedToman)
        assertEquals("1,000,000,000,000,000,000", result.formattedRial)
    }

    // ==========================================
    // Additional Test Vectors & Macro Scales
    // ==========================================

    @Test
    fun testScale_trillionTomanScale10T() {
        val result = PersianNumberUtil.convertRialToToman(10000000000000L)
        assertEquals(10000000000000L, result.rialAmount)
        assertEquals(1000000000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک تریلیون تومان تمام", result.tomanWords)
        assertEquals("ده تریلیون ریال تمام", result.rialWords)
        assertEquals("1,000,000,000,000", result.formattedToman)
        assertEquals("10,000,000,000,000", result.formattedRial)
    }

    @Test
    fun testScale_quadrillionScale10Q() {
        val result = PersianNumberUtil.convertRialToToman(10000000000000000L)
        assertEquals(10000000000000000L, result.rialAmount)
        assertEquals(1000000000000000L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک کادریلیون تومان تمام", result.tomanWords)
        assertEquals("ده کادریلیون ریال تمام", result.rialWords)
        assertEquals("1,000,000,000,000,000", result.formattedToman)
        assertEquals("10,000,000,000,000,000", result.formattedRial)
    }

    @Test
    fun testScale_tenMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(10000000L)
        assertEquals(1000000L, result.tomanAmount)
        assertEquals("یک میلیون تومان تمام", result.tomanWords)
        assertEquals("1,000,000", result.formattedToman)
    }

    @Test
    fun testScale_oneHundredMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(100000000L)
        assertEquals(10000000L, result.tomanAmount)
        assertEquals("ده میلیون تومان تمام", result.tomanWords)
        assertEquals("10,000,000", result.formattedToman)
    }

    @Test
    fun testScale_tenBillionRials() {
        val result = PersianNumberUtil.convertRialToToman(10000000000L)
        assertEquals(1000000000L, result.tomanAmount)
        assertEquals("یک میلیارد تومان تمام", result.tomanWords)
        assertEquals("1,000,000,000", result.formattedToman)
    }

    // ==========================================
    // Parsing & Numeral Normalization Tests
    // ==========================================

    @Test
    fun testParsing_persianFormattedString() {
        val parsed = PersianNumberUtil.parseAmount("۱۲,۵۰۰,۰۰۰,۰۰۰ ریال")
        assertNotNull(parsed)
        assertEquals(12500000000L, parsed)
        val result = PersianNumberUtil.convertRialToToman(parsed!!)
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", result.tomanWords)
    }

    @Test
    fun testParsing_arabicDigits() {
        val parsed = PersianNumberUtil.parseAmount("٥٠٠٠٠")
        assertNotNull(parsed)
        assertEquals(50000L, parsed)
        val result = PersianNumberUtil.convertRialToToman(parsed!!)
        assertEquals("پنج هزار تومان تمام", result.tomanWords)
    }

    @Test
    fun testDigitConversions_bidirectional() {
        val latin = "0123456789"
        val persian = "۰۱۲۳۴۵۶۷۸۹"
        val arabic = "٠١٢٣٤٥٦٧٨٩"

        assertEquals(persian, PersianNumberUtil.toPersianDigits(latin))
        assertEquals(persian, PersianNumberUtil.toPersianDigits(arabic))
        assertEquals(latin, PersianNumberUtil.toEnglishDigits(persian))
        assertEquals(latin, PersianNumberUtil.toEnglishDigits(arabic))
    }

    @Test
    fun testFormatWithCommas_variousScales() {
        assertEquals("0", PersianNumberUtil.formatWithCommas(0L))
        assertEquals("5", PersianNumberUtil.formatWithCommas(5L))
        assertEquals("50,000", PersianNumberUtil.formatWithCommas(50000L))
        assertEquals("1,000,000", PersianNumberUtil.formatWithCommas(1000000L))
        assertEquals("1,250,000,000", PersianNumberUtil.formatWithCommas(1250000000L))
    }

    @Test
    fun testParseAmount_edgeCases() {
        assertNull(PersianNumberUtil.parseAmount(""))
        assertNull(PersianNumberUtil.parseAmount("   "))
        assertNull(PersianNumberUtil.parseAmount("بدون مبلغ"))
        assertEquals(50000L, PersianNumberUtil.parseAmount("50,000 تومان"))
        assertEquals(1000000L, PersianNumberUtil.parseAmount("1 000 000 Rials"))
        assertEquals(2500000L, PersianNumberUtil.parseAmount("۲،۵۰۰،۰۰۰"))
    }

    @Test
    fun testNegativeInput_throwsIllegalArgumentException() {
        try {
            PersianNumberUtil.convertRialToToman(-100L)
            fail("Negative amount should throw IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains("non-negative") == true || e.message?.contains("منفی") == true)
        }
    }
}
