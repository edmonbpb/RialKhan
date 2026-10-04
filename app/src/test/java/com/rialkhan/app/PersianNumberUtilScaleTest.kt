package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * آزمون‌های جدول طبقات، شمارشگر زنده صفرها و کلیدهای میانبر افزودن صفر.
 *
 * این فایل جدا از PersianNumberUtilTest و PersianNumberUtilAdversarialStressTest نوشته شده
 * تا کف آزمون بازگشتی آن دو دست‌نخورده بماند. رشته‌های انتظاری از گره‌های سه‌رقمی خود عدد
 * مشتق شده‌اند، نه از خروجی موتور، و املای طبقات در انتها با کدپوینت میخ می‌شود.
 */
class PersianNumberUtilScaleTest {

    companion object {
        // جدول طبقات، مستقل از موتور و منطبق بر TASKS.md وظیفه ۲.۱ و TEST_INFRA.md سطرهای ۱۵ و ۱۶
        private val EXPECTED_SCALES = listOf(
            "", "هزار", "میلیون", "میلیارد", "تریلیون", "کادریلیون", "کوینتیلیون"
        )

        private const val FA_ZERO = "\u06F0"
        private const val FA_ONE = "\u06F1"
        private const val FA_TWO = "\u06F2"
        private const val FA_FIVE = "\u06F5"
        private const val FA_SIX = "\u06F6"

        private val PERSIAN_DIGIT_RUN = Regex("[\u06F0-\u06F9]+")
        private val LATIN_DIGIT_RUN = Regex("[0-9]")

        /** گره‌های سه‌رقمی [value]، از پیشروترین رقم به سمت یکان. */
        private fun groupsOf(value: Long): List<Int> {
            val groups = ArrayList<Int>()
            var temp = value
            while (temp > 0L) {
                groups.add(0, (temp % 1000L).toInt())
                temp /= 1000L
            }
            return groups
        }

        /** تعداد تکرارهای [token] در [text]؛ شمارش دقیق، تا طبقهٔ افتاده پنهان نماند. */
        private fun occurrences(text: String, token: String): Int {
            if (token.isEmpty()) return 0
            var count = 0
            var from = 0
            while (true) {
                val at = text.indexOf(token, from)
                if (at < 0) return count
                count++
                from = at + token.length
            }
        }

        /** تعداد گره‌های غیرصفر هر طبقه؛ گرهٔ با فاصلهٔ i از یکان، طبقهٔ i است. */
        private fun nonZeroGroupCountPerScale(value: Long): IntArray {
            val groups = groupsOf(value)
            val counts = IntArray(EXPECTED_SCALES.size)
            groups.forEachIndexed { index, group ->
                val scaleIndex = groups.size - 1 - index
                if (group != 0 && scaleIndex in counts.indices) counts[scaleIndex]++
            }
            return counts
        }

        /** ۱۰ به توان ۰ تا ۱۸؛ ۱۰ به توان ۱۹ دیگر در Long جا نمی‌شود. */
        private fun powersOfTen(): List<Long> {
            val list = ArrayList<Long>()
            var power = 1L
            while (true) {
                list.add(power)
                if (power > Long.MAX_VALUE / 10L) return list
                power *= 10L
            }
        }
    }

    // =========================================================================
    // 1. ۱۰^۱۵ و بالاتر: نگارش دقیق و بدون افت گره
    // =========================================================================

    @Test
    fun tenToTheFifteenIsWrittenAsOneKadrilion() {
        assertEquals("یک کادریلیون", PersianNumberUtil.numberToPersianWords(1_000_000_000_000_000L))
        assertEquals("یکصد تریلیون تومان تمام",
            PersianNumberUtil.convertRialToToman(1_000_000_000_000_000L).tomanWords)
    }

    @Test
    fun tenToTheTwelveIsWrittenAsOneTrilion() {
        assertEquals("یک تریلیون", PersianNumberUtil.numberToPersianWords(1_000_000_000_000L))
    }

    @Test
    fun tenToTheEighteenIsWrittenAsOneKuintilion() {
        assertEquals("یک کوینتیلیون", PersianNumberUtil.numberToPersianWords(1_000_000_000_000_000_000L))
    }

    /**
     * کادریلیون غیرگرد، دسته‌بندی‌شده دستی:
     * 2 | 345 | 678 | 901 | 234 | 567 -> کادریلیون، تریلیون، میلیارد، میلیون، هزار، یکان.
     */
    @Test
    fun nonRoundQuadrillionWordsMatchHandComputation() {
        val expected = "دو کادریلیون و سیصد و چهل و پنج تریلیون و ششصد و هفتاد و هشت میلیارد" +
            " و نهصد و یک میلیون و دویست و سی و چهار هزار و پانصد و شصت و هفت"
        assertEquals(expected, PersianNumberUtil.numberToPersianWords(2_345_678_901_234_567L))
    }

    /** 1 | 234 | 567 | 890 | 123 | 456 -> شش گرهٔ غیرصفر، هیچ‌کدام نباید افت کند. */
    @Test
    fun secondNonRoundQuadrillionWordsMatchHandComputation() {
        val expected = "یک کادریلیون و دویست و سی و چهار تریلیون و پانصد و شصت و هفت میلیارد" +
            " و هشتصد و نود میلیون و یکصد و بیست و سه هزار و چهارصد و پنجاه و شش"
        assertEquals(expected, PersianNumberUtil.numberToPersianWords(1_234_567_890_123_456L))
    }

    /** گره‌های صفر میانی حذف می‌شوند، بدون اینکه نام طبقهٔ گره‌های دیگر جابه‌جا بخورد. */
    @Test
    fun emptyMiddleScalesAreSkippedWithoutShiftingTheRest() {
        assertEquals("یک کادریلیون و دو تریلیون",
            PersianNumberUtil.numberToPersianWords(1_002_000_000_000_000L))
        assertEquals("یک کادریلیون و یک",
            PersianNumberUtil.numberToPersianWords(1_000_000_000_000_001L))
        assertEquals("پنج کادریلیون",
            PersianNumberUtil.numberToPersianWords(5_000_000_000_000_000L))
    }

    @Test
    fun longMaxValueKeepsAllSevenGroups() {
        val expected = "نه کوینتیلیون و دویست و بیست و سه کادریلیون و سیصد و هفتاد و دو تریلیون" +
            " و سی و شش میلیارد و هشتصد و پنجاه و چهار میلیون و هفتصد و هفتاد و پنج هزار و هشتصد و هفت"
        val words = PersianNumberUtil.numberToPersianWords(Long.MAX_VALUE)
        assertEquals(expected, words)
        assertEquals(7, groupsOf(Long.MAX_VALUE).size)
        assertEquals(7, EXPECTED_SCALES.size)
        assertNotEquals(PersianNumberUtil.UNSUPPORTED_SCALE_MARKER, words)
    }

    // =========================================================================
    // 2. خاصیت «بدون برش»: هر گرهٔ غیرصفر باید نام طبقهٔ خودش را داشته باشد
    // =========================================================================

    @Test
    fun everyNonZeroGroupContributesItsScaleWord() {
        val values = ArrayList<Long>()
        for (power in powersOfTen()) {
            values.add(power)
            for (multiplier in longArrayOf(2L, 5L, 7L, 11L, 99L, 123L, 500L, 999L)) {
                val scaled = power * multiplier
                if (scaled > 0L && scaled <= Long.MAX_VALUE) values.add(scaled)
            }
        }
        values.add(Long.MAX_VALUE)
        values.add(2_345_678_901_234_567L)
        values.add(1_234_567_890_123_456L)

        for (value in values) {
            val words = PersianNumberUtil.numberToPersianWords(value)
            assertNotEquals(
                "مقدار $value نباید خارج از جدول طبقات گزارش شود",
                PersianNumberUtil.UNSUPPORTED_SCALE_MARKER, words
            )
            val counts = nonZeroGroupCountPerScale(value)
            for (scaleIndex in 1 until EXPECTED_SCALES.size) {
                assertEquals(
                    "طبقهٔ ${EXPECTED_SCALES[scaleIndex]} در $value (حروف: $words)",
                    counts[scaleIndex],
                    occurrences(words, EXPECTED_SCALES[scaleIndex])
                )
            }
        }
    }

    @Test
    fun noLongMagnitudeEverFallsBackToTheRefusalMarker() {
        for (power in powersOfTen()) {
            val words = PersianNumberUtil.numberToPersianWords(power)
            assertNotEquals(PersianNumberUtil.UNSUPPORTED_SCALE_MARKER, words)
            assertFalse(words.isEmpty())
        }
        assertNotEquals(PersianNumberUtil.UNSUPPORTED_SCALE_MARKER,
            PersianNumberUtil.numberToPersianWords(Long.MAX_VALUE))
        assertNotEquals(PersianNumberUtil.UNSUPPORTED_SCALE_MARKER,
            PersianNumberUtil.numberToPersianWords(Long.MIN_VALUE))
    }

    // =========================================================================
    // 3. Long.MIN_VALUE: قدرمطلقش در Long جا نمی‌شود، پس نگارش آماده دارد
    // =========================================================================

    @Test
    fun longMinValueSpellingIsUnchanged() {
        // 9 | 223 | 372 | 036 | 854 | 775 | 808 تنها اختلافش با MAX گرهٔ یکان است
        val expected = "منفی نه کوینتیلیون و دویست و بیست و سه کادریلیون و سیصد و هفتاد و دو تریلیون" +
            " و سی و شش میلیارد و هشتصد و پنجاه و چهار میلیون و هفتصد و هفتاد و پنج هزار و هشتصد و هشت"
        assertEquals(expected, PersianNumberUtil.numberToPersianWords(Long.MIN_VALUE))
        assertTrue(PersianNumberUtil.numberToPersianWords(Long.MIN_VALUE).startsWith("منفی "))
    }

    @Test
    fun longMinValueDoesNotRecurseForever() {
        // -Long.MIN_VALUE == Long.MIN_VALUE؛ بدون سپر خاص این خط بی‌پایان تکرار می‌شد
        val words = PersianNumberUtil.numberToPersianWords(Long.MIN_VALUE)
        assertTrue(words.contains("کوینتیلیون"))
        assertTrue(words.contains("کادریلیون"))
        assertEquals(6, EXPECTED_SCALES.count { words.contains(it) && it.isNotEmpty() })
    }

    @Test
    fun ordinaryNegativeValuesKeepTheManfiPrefix() {
        assertEquals("منفی یکصد و بیست و پنج", PersianNumberUtil.numberToPersianWords(-125L))
        assertEquals("منفی یک کادریلیون",
            PersianNumberUtil.numberToPersianWords(-1_000_000_000_000_000L))
    }

    // =========================================================================
    // 4. اینواریانت ساختاری: جدول طبقات باید گره‌های Long.MAX_VALUE را بپوشاند
    // =========================================================================

    @Test
    fun scaleTableIsLongEnoughForEveryLongGroup() {
        val groupsNeededForLongMax = groupsOf(Long.MAX_VALUE).size
        assertEquals(7, groupsNeededForLongMax)
        assertTrue(
            "جدول طبقات کوتاه‌تر از گره‌های Long.MAX_VALUE است: " +
                "${EXPECTED_SCALES.size} < $groupsNeededForLongMax",
            EXPECTED_SCALES.size >= groupsNeededForLongMax
        )
        // فقط توان‌های سه‌ضربی طبقه می‌گیرند؛ ۱۰ و ۱۰۰ «ده» و «صد»ند نه «یک»+طبقه.
        for ((powerIndex, power) in powersOfTen().withIndex()) {
            if (powerIndex % 3 != 0) continue
            val expectedWord = EXPECTED_SCALES[powerIndex / 3]
            val words = PersianNumberUtil.numberToPersianWords(power)
            if (expectedWord.isEmpty()) {
                assertEquals("یک", words)
            } else {
                assertEquals("یک $expectedWord", words)
            }
        }
    }

    // =========================================================================
    // 5. جدول کامل شمارشگر زنده صفرها (PRD.md §4.2)
    // =========================================================================

    @Test
    fun scaleWordForCoversTheWholeZeroCountTable() {
        val expected = mapOf(
            1 to "ده",
            2 to "صد",
            3 to "هزار",
            4 to "ده هزار",
            5 to "صد هزار",
            6 to "میلیون",
            7 to "ده میلیون",
            8 to "صد میلیون",
            9 to "میلیارد",
            10 to "ده میلیارد",
            11 to "صد میلیارد",
            12 to "تریلیون",
            13 to "ده تریلیون",
            14 to "صد تریلیون",
            15 to "کادریلیون",
            16 to "ده کادریلیون",
            17 to "صد کادریلیون",
            18 to "کوینتیلیون"
        )
        assertEquals(18, expected.size)
        for ((zeroCount, name) in expected) {
            assertEquals("$zeroCount صفر", name, PersianNumberUtil.scaleWordFor(zeroCount))
        }
    }

    @Test
    fun scaleWordForRefusesCountsOutsideTheTable() {
        val marker = PersianNumberUtil.UNSUPPORTED_SCALE_MARKER
        val quintillion = EXPECTED_SCALES[6]
        assertEquals(marker, PersianNumberUtil.scaleWordFor(0))
        assertEquals(marker, PersianNumberUtil.scaleWordFor(-1))
        // ۱۹ و ۲۰ صفر هنوز با همان جدول ساخته می‌شوند؛ رد کردن از ۲۱ صفر شروع می‌شود.
        assertEquals("ده $quintillion", PersianNumberUtil.scaleWordFor(19))
        assertEquals("صد $quintillion", PersianNumberUtil.scaleWordFor(20))
        assertEquals(marker, PersianNumberUtil.scaleWordFor(21))
        assertEquals(marker, PersianNumberUtil.scaleWordFor(100))
    }

    @Test
    fun zeroCountDescriptionMatchesTheLiveCounterCopy() {
        val expected = mapOf(
            10L to "۱ صفر: ده",
            100L to "۲ صفر: صد",
            1_000L to "۳ صفر: هزار",
            10_000L to "۴ صفر: ده هزار",
            100_000L to "۵ صفر: صد هزار",
            1_000_000L to "۶ صفر: میلیون",
            10_000_000L to "۷ صفر: ده میلیون",
            100_000_000L to "۸ صفر: صد میلیون",
            1_000_000_000L to "۹ صفر: میلیارد",
            10_000_000_000L to "۱۰ صفر: ده میلیارد",
            100_000_000_000L to "۱۱ صفر: صد میلیارد",
            1_000_000_000_000L to "۱۲ صفر: تریلیون",
            10_000_000_000_000L to "۱۳ صفر: ده تریلیون",
            100_000_000_000_000L to "۱۴ صفر: صد تریلیون",
            1_000_000_000_000_000L to "۱۵ صفر: کادریلیون",
            10_000_000_000_000_000L to "۱۶ صفر: ده کادریلیون",
            100_000_000_000_000_000L to "۱۷ صفر: صد کادریلیون",
            1_000_000_000_000_000_000L to "۱۸ صفر: کوینتیلیون"
        )
        assertEquals(18, expected.size)
        for ((amount, copy) in expected) {
            assertEquals(copy, PersianNumberUtil.zeroCountDescription(amount))
        }
    }

    @Test
    fun thePrdNamedZeroCounterRowsAreExact() {
        assertEquals("۲ صفر: صد", PersianNumberUtil.zeroCountDescription(100L))
        assertEquals("۳ صفر: هزار", PersianNumberUtil.zeroCountDescription(1_000L))
        assertEquals("۵ صفر: صد هزار", PersianNumberUtil.zeroCountDescription(100_000L))
        assertEquals("۶ صفر: میلیون", PersianNumberUtil.zeroCountDescription(1_000_000L))
        assertEquals("۹ صفر: میلیارد", PersianNumberUtil.zeroCountDescription(1_000_000_000L))
        assertEquals("۱۲ صفر: تریلیون", PersianNumberUtil.zeroCountDescription(1_000_000_000_000L))
        assertEquals("۱۵ صفر: کادریلیون", PersianNumberUtil.zeroCountDescription(1_000_000_000_000_000L))
    }

    @Test
    fun zeroCounterCountsAreWrittenInPersianDigitsOnly() {
        val copy = PersianNumberUtil.zeroCountDescription(1_000_000L)
        assertNotNull("تعداد صفرها باید با ارقام فارسی نوشته شود", PERSIAN_DIGIT_RUN.find(copy))
        assertFalse("ارقام لاتین در شمارشگر زنده مجاز نیست", LATIN_DIGIT_RUN.containsMatchIn(copy))
        assertEquals(FA_SIX + " صفر: میلیون", copy)
    }

    @Test
    fun singleDigitAmountsNeverProduceAZeroZeroCopy() {
        val neverSay = FA_ZERO + " صفر"
        for (digit in 0L..9L) {
            val copy = PersianNumberUtil.zeroCountDescription(digit)
            assertEquals(PersianNumberUtil.SINGLE_DIGIT_LABEL, copy)
            assertEquals("یک رقم", copy)
            assertFalse("شمارشگر نباید «۰ صفر» بگوید", copy.contains(neverSay))
            assertFalse(copy.contains(FA_ZERO))
        }
        assertEquals(PersianNumberUtil.SINGLE_DIGIT_LABEL, PersianNumberUtil.zeroCountDescription(-1L))
        assertEquals(PersianNumberUtil.SINGLE_DIGIT_LABEL, PersianNumberUtil.zeroCountDescription(-9L))
    }

    @Test
    fun zeroCountDescriptionFollowsTheMagnitudeNotTheSign() {
        assertEquals(PersianNumberUtil.zeroCountDescription(1_000_000L),
            PersianNumberUtil.zeroCountDescription(-1_000_000L))
        assertEquals("۱۸ صفر: کوینتیلیون", PersianNumberUtil.zeroCountDescription(Long.MIN_VALUE))
        assertEquals("۱۸ صفر: کوینتیلیون", PersianNumberUtil.zeroCountDescription(Long.MAX_VALUE))
    }

    // =========================================================================
    // 6. کلیدهای خالص میانبر افزودن صفر
    // =========================================================================

    @Test
    fun zeroShortcutCountsAndLabelsFollowThePrd() {
        assertEquals(2, PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS.zeroCount)
        assertEquals(3, PersianNumberUtil.ZeroShortcut.ADD_THREE_ZEROS.zeroCount)
        assertEquals(6, PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS.zeroCount)
        assertEquals(9, PersianNumberUtil.ZeroShortcut.ADD_NINE_ZEROS.zeroCount)
        assertEquals(12, PersianNumberUtil.ZeroShortcut.ADD_TWELVE_ZEROS.zeroCount)
        assertEquals(15, PersianNumberUtil.ZeroShortcut.ADD_FIFTEEN_ZEROS.zeroCount)

        assertEquals("+۰۰ صد", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS.labelFa)
        assertEquals("+۰۰۰ هزار", PersianNumberUtil.ZeroShortcut.ADD_THREE_ZEROS.labelFa)
        assertEquals("+۶ صفر میلیون", PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS.labelFa)
        assertEquals(6, PersianNumberUtil.ZeroShortcut.values().size)
    }

    @Test
    fun applyZeroShortcutAppendsExactlyTheKeyCount() {
        assertEquals("500", PersianNumberUtil.applyZeroShortcut(
            "5", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        assertEquals("5000", PersianNumberUtil.applyZeroShortcut(
            "5", PersianNumberUtil.ZeroShortcut.ADD_THREE_ZEROS))
        assertEquals("1000000", PersianNumberUtil.applyZeroShortcut(
            "1", PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS))
        assertEquals("1000000000", PersianNumberUtil.applyZeroShortcut(
            "1", PersianNumberUtil.ZeroShortcut.ADD_NINE_ZEROS))
        assertEquals("1000000000000", PersianNumberUtil.applyZeroShortcut(
            "1", PersianNumberUtil.ZeroShortcut.ADD_TWELVE_ZEROS))
        assertEquals("1000000000000000", PersianNumberUtil.applyZeroShortcut(
            "1", PersianNumberUtil.ZeroShortcut.ADD_FIFTEEN_ZEROS))
        // خروجی روی همان موتور حروف می‌نشیند و رقم و حروف یکی می‌مانند
        val quadrillion = PersianNumberUtil.applyZeroShortcut(
            "1", PersianNumberUtil.ZeroShortcut.ADD_FIFTEEN_ZEROS).toLong()
        assertEquals("یک کادریلیون", PersianNumberUtil.numberToPersianWords(quadrillion))
        assertEquals("۱۵ صفر: کادریلیون", PersianNumberUtil.zeroCountDescription(quadrillion))
    }

    @Test
    fun applyZeroShortcutNormalisesDigitsAndDropsSeparators() {
        assertEquals("5000000", PersianNumberUtil.applyZeroShortcut(
            "۵۰،۰۰۰", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        assertEquals("12000", PersianNumberUtil.applyZeroShortcut(
            "١٢", PersianNumberUtil.ZeroShortcut.ADD_THREE_ZEROS))
        assertEquals("100000", PersianNumberUtil.applyZeroShortcut(
            "۱٬۰۰۰", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        assertEquals("700", PersianNumberUtil.applyZeroShortcut(
            "0007", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        assertEquals("1000000000000", PersianNumberUtil.applyZeroShortcut(
            "1\u00A0000\u00A0000", PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS))
    }

    @Test
    fun applyZeroShortcutIsANoOpWithoutSignificantDigits() {
        for (key in PersianNumberUtil.ZeroShortcut.values()) {
            assertEquals("", PersianNumberUtil.applyZeroShortcut("", key))
            assertEquals("", PersianNumberUtil.applyZeroShortcut("   ", key))
            assertEquals("", PersianNumberUtil.applyZeroShortcut("0", key))
            assertEquals("", PersianNumberUtil.applyZeroShortcut("۰۰", key))
            assertEquals("", PersianNumberUtil.applyZeroShortcut("ریال", key))
        }
    }

    @Test
    fun applyZeroShortcutResultNeverOverflowsLong() {
        val safeBases = listOf("", "0", "7", "12", "999", "1000000", "۵۰۰۰۰۰", "١٢٣",
            "922337203685477580", "9223372036854775807")
        for (key in PersianNumberUtil.ZeroShortcut.values()) {
            for (base in safeBases) {
                val result = PersianNumberUtil.applyZeroShortcut(base, key)
                if (result.isEmpty()) continue
                assertNotNull("$base به‌همراه $key صفر = $result باید در Long جا شود",
                    result.toLongOrNull())
                assertTrue(result.length <= 19)
            }
        }
    }

    /** صفرها یکی‌یکی افزوده می‌شوند، پس نزدیک سقف، همان‌جا که Long می‌ایستد قطع می‌شود. */
    @Test
    fun applyZeroShortcutStopsAtTheLargestValueThatStillFits() {
        assertEquals("9223372036854775800", PersianNumberUtil.applyZeroShortcut(
            "922337203685477580", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        // 9224 با پانزده صفر از MAX عبور می‌کند؛ فقط چهارده صفر، یعنی ۱۸ رقم، جا می‌شود
        assertEquals("922400000000000000", PersianNumberUtil.applyZeroShortcut(
            "9224", PersianNumberUtil.ZeroShortcut.ADD_FIFTEEN_ZEROS))
        assertEquals("9223000000000000000", PersianNumberUtil.applyZeroShortcut(
            "9223", PersianNumberUtil.ZeroShortcut.ADD_FIFTEEN_ZEROS))
        // آستانهٔ دقیق: «۹۲۲۳۳۷۲۰۳۶۸۵۴۷۷۵۸۱۰» از MAX بزرگ‌تر است، پس صفری افزوده نمی‌شود
        assertEquals("922337203685477581", PersianNumberUtil.applyZeroShortcut(
            "922337203685477581", PersianNumberUtil.ZeroShortcut.ADD_TWO_ZEROS))
        assertEquals("9223372036854775807", PersianNumberUtil.applyZeroShortcut(
            "9223372036854775807", PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS))
    }

    @Test
    fun applyZeroShortcutLeavesAnUnrepresentableFieldToTheParser() {
        val tooBig = "99999999999999999999"
        assertEquals(tooBig, PersianNumberUtil.applyZeroShortcut(
            tooBig, PersianNumberUtil.ZeroShortcut.ADD_SIX_ZEROS))
        assertNull(PersianNumberUtil.parseAmount(tooBig))
    }

    // =========================================================================
    // 7. کف آزمون بازگشتی: جدول §1 TEST_PLAN.md باید بدون هیچ تغییری ثابت بماند
    // =========================================================================

    @Test
    fun testPlanSectionOneVectorsAreStillExact() {
        val vectors = listOf(
            0L to "صفر تومان تمام",
            5L to "نیم تومان (پنج ریال)",
            10L to "یک تومان تمام",
            50_000L to "پنج هزار تومان تمام",
            1_000_000L to "یکصد هزار تومان تمام",
            15_000_000L to "یک میلیون و پانصد هزار تومان تمام",
            1_000_000_000L to "یکصد میلیون تومان تمام",
            12_500_000_000L to "یک میلیارد و دویست و پنجاه میلیون تومان تمام",
            1_000_000_000_000L to "یکصد میلیارد تومان تمام"
        )
        assertEquals(9, vectors.size)
        for ((rial, words) in vectors) {
            assertEquals(words, PersianNumberUtil.convertRialToToman(rial).tomanWords)
        }
    }

    // =========================================================================
    // 8. میخ‌کوبی املای طبقات با کدپوینت: دو حرف U+064A و U+0643 عربی
    //    نباید جای U+06CC و U+06A9 فارسی را بگیرند.
    // =========================================================================

    @Test
    fun scaleSpellingsArePinnedByCodepoints() {
        val hezar = "\u0647\u0632\u0627\u0631"
        val milion = "\u0645\u06cc\u0644\u06cc\u0648\u0646"
        val miliard = "\u0645\u06cc\u0644\u06cc\u0627\u0631\u062f"
        val trilion = "\u062a\u0631\u06cc\u0644\u06cc\u0648\u0646"
        val kadrilion = "\u06a9\u0627\u062f\u0631\u06cc\u0644\u06cc\u0648\u0646"
        val kuintilion = "\u06a9\u0648\u06cc\u0646\u062a\u06cc\u0644\u06cc\u0648\u0646"

        val yek = "\u06cc\u06a9"
        val sefr = "\u0635\u0641\u0631"
        val dah = "\u062f\u0647"
        val sad = "\u0635\u062f"

        assertEquals("$yek $hezar", PersianNumberUtil.numberToPersianWords(1_000L))
        assertEquals("$yek $milion", PersianNumberUtil.numberToPersianWords(1_000_000L))
        assertEquals("$yek $miliard", PersianNumberUtil.numberToPersianWords(1_000_000_000L))
        assertEquals("$yek $trilion", PersianNumberUtil.numberToPersianWords(1_000_000_000_000L))
        assertEquals("$yek $kadrilion", PersianNumberUtil.numberToPersianWords(1_000_000_000_000_000L))
        assertEquals("$yek $kuintilion", PersianNumberUtil.numberToPersianWords(1_000_000_000_000_000_000L))

        assertEquals(dah, PersianNumberUtil.scaleWordFor(1))
        assertEquals(sad, PersianNumberUtil.scaleWordFor(2))
        assertEquals(hezar, PersianNumberUtil.scaleWordFor(3))
        assertEquals("$sad $hezar", PersianNumberUtil.scaleWordFor(5))
        assertEquals(milion, PersianNumberUtil.scaleWordFor(6))
        assertEquals(miliard, PersianNumberUtil.scaleWordFor(9))
        assertEquals(trilion, PersianNumberUtil.scaleWordFor(12))
        assertEquals(kadrilion, PersianNumberUtil.scaleWordFor(15))
        assertEquals(kuintilion, PersianNumberUtil.scaleWordFor(18))

        assertEquals("$FA_SIX $sefr: $milion", PersianNumberUtil.zeroCountDescription(1_000_000L))
        assertEquals("$FA_ONE$FA_TWO $sefr: $trilion",
            PersianNumberUtil.zeroCountDescription(1_000_000_000_000L))
        assertEquals("$FA_ONE$FA_FIVE $sefr: $kadrilion",
            PersianNumberUtil.zeroCountDescription(1_000_000_000_000_000L))

        val arabicYehMilion = "\u0645\u064a\u0644\u064a\u0648\u0646"
        val arabicKafKadrilion = "\u0643\u0627\u062f\u0631\u06cc\u0644\u06cc\u0648\u0646"
        assertNotEquals(arabicYehMilion, PersianNumberUtil.scaleWordFor(6))
        assertNotEquals(arabicKafKadrilion, PersianNumberUtil.scaleWordFor(15))
        assertFalse(PersianNumberUtil.scaleWordFor(6).contains('\u064A'))
        assertFalse(PersianNumberUtil.scaleWordFor(15).contains('\u0643'))
        assertTrue(PersianNumberUtil.scaleWordFor(15).contains('\u06A9'))
    }

    @Test
    fun refusalMarkerIsPersianAndCarriesNoDigits() {
        val marker = PersianNumberUtil.UNSUPPORTED_SCALE_MARKER
        assertTrue(marker.contains('\u062E')) // خ
        assertTrue(marker.contains('\u062C')) // ج
        assertFalse(LATIN_DIGIT_RUN.containsMatchIn(marker))
        assertFalse(marker.contains(FA_ZERO))
        assertEquals("خارج از محدوده", marker)
    }
}
