package com.rialkhan.app.domain.engine

import com.rialkhan.app.data.model.ConversionResult
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * هسته محاسباتی مالی و زبانی اپلیکیشن ریال‌خوان.
 *
 * قابلیت‌ها:
 * ۱. محاسبات ریال به تومان با دقت ۱۰۰٪ بر بستر داده‌های ۶۴ بیتی Long بدون خطای سرریز.
 * ۲. مدیریت ویژه باقیمانده‌های خرد، به ویژه نیم تومان (۵ ریال) به صورت "نیم تومان (پنج ریال)" و "نه و نیم تومان (نود و پنج ریال)".
 * ۳. تبدیل اعداد به حروف فارسی سلیس تا سطح کادریلیون (10^15) و کوینتیلیون (10^18) با نگارش رسمی بانکی (یکصد به جای صد، پانصد و یک هزار).
 * ۴. تبدیل دوطرفه ارقام میان انگلیسی (0-9)، فارسی (۰-۹) و عربی (٠-٩).
 * ۵. تفکیک سه‌رقمی استاندارد با ویرگول.
 * ۶. استخراج و پارس ایمن مبالغ از رشته‌های متنی آلوده به کاما، برچسب‌ها و فاصله‌ها.
 * ۷. شمارشگر زنده صفرها («۶ صفر: میلیون») و کلیدهای خالص میانبر افزودن صفر با سقف Long.MAX_VALUE.
 *
 * صادقانه بودن خروجی حروفی یک الزام است، نه یک بهبود: هر گرهٔ سه‌رقمی که طبقاتش در جدول
 * [SCALES] وجود نداشته باشد باید به جای نوشتن یک رشتهٔ باورپذیر نادرست، [UNSUPPORTED_SCALE_MARKER]
 * برگردد.
 */
object PersianNumberUtil {

    private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    private val ENGLISH_DIGITS = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9')

    private val ONES = arrayOf(
        "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه"
    )

    private val TEENS = arrayOf(
        "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده",
        "شانزده", "هفده", "هجده", "نوزده"
    )

    private val TENS = arrayOf(
        "", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"
    )

    // در نگارش رسمی اسناد بانکی و TEST_PLAN.md، عدد ۱۰۰ به صورت «یکصد» نوشته می‌شود
    private val HUNDREDS = arrayOf(
        "", "یکصد", "دویست", "سیصد", "چهارصد", "پانصد",
        "ششصد", "هفتصد", "هشتصد", "نهصد"
    )

    // طبقات سه‌رقمی مقیاس عددی.
    // طول این جدول باید از تعداد گره‌های سه‌رقمی Long.MAX_VALUE (هفت گره) بیشتر یا برابر باشد؛
    // کمبود یک طبقه، گرهٔ پیشرو را بدون نام می‌گذارد و حروف با رقم‌ها اختلاف می‌کند.
    private val SCALES = arrayOf(
        "",
        "هزار",
        "میلیون",
        "میلیارد",
        "تریلیون",
        "کادریلیون",
        "کوینتیلیون"
    )

    /** نشانگر صریح: مقداری که با جدول طبقات موجود قابل بیان نیست. */
    const val UNSUPPORTED_SCALE_MARKER = "خارج از محدوده"

    /** متن شمارشگر زنده برای ارقام تک‌رقمی؛ هرگز «۰ صفر» تولید نمی‌شود. */
    const val SINGLE_DIGIT_LABEL = "یک رقم"

    private const val LONG_MAX_DIGITS = "9223372036854775807"

    /**
     * تبدیل تمامی ارقام انگلیسی و عربی موجود در [input] به ارقام فارسی (۰-۹).
     */
    fun toPersianDigits(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '0'..'9' -> sb.append(PERSIAN_DIGITS[ch - '0'])
                in '\u0660'..'\u0669' -> sb.append(PERSIAN_DIGITS[ch - '\u0660'])
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * تبدیل تمامی ارقام فارسی (۰-۹) و عربی (٠-٩) در [input] به ارقام استاندارد لاتین/انگلیسی (0-9).
     */
    fun toEnglishDigits(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u06F0'..'\u06F9' -> sb.append(ENGLISH_DIGITS[ch - '\u06F0'])
                in '\u0660'..'\u0669' -> sb.append(ENGLISH_DIGITS[ch - '\u0660'])
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * تفکیک سه‌رقم‌سه‌رقم عدد با ویرگول استاندارد (مثال: 1250000000 -> "1,250,000,000").
     */
    fun formatWithCommas(number: Long): String {
        val symbols = DecimalFormatSymbols(Locale.US).apply {
            groupingSeparator = ','
        }
        val formatter = DecimalFormat("#,##0", symbols)
        return formatter.format(number)
    }

    /**
     * B-16 — the grouping mark a *displayed* number carries.
     *
     * [formatWithCommas] groups with the ASCII comma because that is a machine string; the mark an
     * Iranian eye reads as a thousands separator is U+066C, and «۱,۴۸۵,۰۰۰» with a Latin comma is the
     * same mistake T-27 called a separator error on the one figure this app may not get wrong. Only
     * strings going to the screen or into the export pass through here. A number copied off the screen
     * still pastes back to the same amount, because [parseAmount] keeps digits and nothing else.
     */
    fun toPersianGrouping(input: String): String = input.replace(',', '\u066C')

    /**
     * B-16 / B-19 — the one rule that turns a stored amount into the grouped string a user reads.
     *
     * The three calls it wraps are the whole recipe: group with the ASCII comma ([formatWithCommas]),
     * swap the glyphs ([toPersianDigits]), swap the mark for U+066C ([toPersianGrouping]). It is on the
     * engine side so `MainViewModel` and the export path can reach it without importing a view, and it
     * has three names for the one body: this function, `UiKit.persianAmount` (`UiKit.kt:199`) in the view
     * layer, and `persianMoneyFa` (`MainViewModel.kt:1226`) on the exported row.
     *
     * A display site that restates the three calls instead of calling this is the drift B-16 was
     * reopened for: four sites, one rule, and one figure read two ways — the OCR candidate chip on the
     * scan screen kept the paper's Latin comma while the history row on the history screen showed
     * U+066C. Two different screens, and the same disagreement either way.
     */
    fun toPersianAmount(value: Long): String =
        toPersianGrouping(toPersianDigits(formatWithCommas(value)))

    /**
     * B-16 — the string-input sibling of [toPersianAmount]: text the engine already grouped
     * and punctuated, now as the user reads it.
     *
     * [toPersianAmount] takes the stored `Long` and does the grouping itself; this one takes a string
     * that is grouped already — a percent, a row count, a timestamp, a character limit, a figure the
     * vision engine refused — and maps the digits plus the ASCII thousands comma and nothing else.
     * A separator the app never chose (the paper's `،` or a space) therefore stays untouched here,
     * exactly as [toPersianGrouping] documents.
     *
     * It sits engine-side for the layering reason only: a display string is needed in `data/` and in
     * the ViewModel, and neither may import a view file to get one.
     */
    fun toPersianDisplay(input: String): String = toPersianGrouping(toPersianDigits(input))

    /**
     * تبدیل عدد به حروف سلیس فارسی تا سقف کادریلیون (10^15) و کوینتیلیون (10^18).
     *
     * مثال:
     * - 0 -> "صفر"
     * - 100 -> "یکصد"
     * - 1000 -> "یک هزار"
     * - 1250000000 -> "یک میلیارد و دویست و پنجاه میلیون"
     *
     * اگر روزی جدول طبقات کوتاه‌تر از گره‌های عدد بماند، خروجی [UNSUPPORTED_SCALE_MARKER] است
     * و نه رشته‌ای که طبقهٔ گم‌شده را سایلنت حذف می‌کند.
     */
    fun numberToPersianWords(number: Long): String {
        if (number == 0L) return "صفر"
        if (number < 0L) {
            // negation of Long.MIN_VALUE overflows back to itself, so the magnitude is spelled out once
            if (number == Long.MIN_VALUE) {
                return "منفی نه کوینتیلیون و دویست و بیست و سه کادریلیون و سیصد و هفتاد و دو تریلیون و سی و شش میلیارد و هشتصد و پنجاه و چهار میلیون و هفتصد و هفتاد و پنج هزار و هشتصد و هشت"
            }
            return "منفی ${numberToPersianWords(-number)}"
        }

        var temp = number
        val chunkParts = mutableListOf<String>()
        var scaleIndex = 0

        while (temp > 0L) {
            if (scaleIndex >= SCALES.size) return UNSUPPORTED_SCALE_MARKER
            val chunk = (temp % 1000L).toInt()
            if (chunk > 0) {
                val wordsForChunk = convertThreeDigitChunk(chunk)
                val scale = SCALES[scaleIndex]
                val chunkString = if (scale.isNotEmpty()) {
                    "$wordsForChunk $scale"
                } else {
                    wordsForChunk
                }
                chunkParts.add(0, chunkString)
            }
            temp /= 1000L
            scaleIndex++
        }

        return chunkParts.joinToString(" و ")
    }

    private fun convertThreeDigitChunk(chunk: Int): String {
        val hundreds = chunk / 100
        val remainder = chunk % 100
        val parts = mutableListOf<String>()

        if (hundreds > 0) {
            parts.add(HUNDREDS[hundreds])
        }

        if (remainder > 0) {
            if (remainder < 10) {
                parts.add(ONES[remainder])
            } else if (remainder in 10..19) {
                parts.add(TEENS[remainder - 10])
            } else {
                val tens = remainder / 10
                val ones = remainder % 10
                parts.add(TENS[tens])
                if (ones > 0) {
                    parts.add(ONES[ones])
                }
            }
        }

        return parts.joinToString(" و ")
    }

    // =========================================================================
    // شمارشگر زنده صفرها و کلیدهای میانبر افزودن صفر (PRD.md §4.2)
    // =========================================================================

    /**
     * کلیدهای میانبر صفحهٔ ورود دستی. [labelFa] دقیقاً همان برچسبی است که PRD.md §4.2 می‌خواهد
     * (+۰۰ صد، +۰۰۰ هزار، +۶ صفر میلیون) تا لایهٔ رابط فقط این جدول را بخواند.
     */
    enum class ZeroShortcut(val zeroCount: Int, val labelFa: String) {
        ADD_TWO_ZEROS(2, "+۰۰ صد"),
        ADD_THREE_ZEROS(3, "+۰۰۰ هزار"),
        ADD_SIX_ZEROS(6, "+۶ صفر میلیون"),
        ADD_NINE_ZEROS(9, "+۹ صفر میلیارد"),
        ADD_TWELVE_ZEROS(12, "+۱۲ صفر تریلیون"),
        ADD_FIFTEEN_ZEROS(15, "+۱۵ صفر کادریلیون")
    }

    /**
     * نام فارسی طبقهٔ مربوط به [zeroCount] صفر متوالی، بر پایهٔ همان جدول [SCALES]:
     * ۲ -> «صد»، ۳ -> «هزار»، ۵ -> «صد هزار»، ۶ -> «میلیون»، ۹ -> «میلیارد»،
     * ۱۲ -> «تریلیون»، ۱۵ -> «کادریلیون»، ۱۸ -> «کوینتیلیون».
     *
     * نگارش «صد» در این جدول با نگارش بانکی «یکصد» در حروف عدد تفاوت عامدانهٔ جایگاه است:
     * اینجا نام طبقه آمده، نه مقدار. طبقات بیرون از جدول -> [UNSUPPORTED_SCALE_MARKER].
     */
    fun scaleWordFor(zeroCount: Int): String {
        if (zeroCount < 1) return UNSUPPORTED_SCALE_MARKER
        val scaleIndex = zeroCount / 3
        val offset = zeroCount % 3
        if (scaleIndex >= SCALES.size) return UNSUPPORTED_SCALE_MARKER
        val scale = SCALES[scaleIndex]
        return when (offset) {
            0 -> scale
            1 -> if (scale.isEmpty()) "ده" else "ده $scale"
            else -> if (scale.isEmpty()) "صد" else "صد $scale"
        }
    }

    /**
     * شمارشگر زنده صفرها: تعداد رقم‌های [rialAmount] منهای یک را به طبقهٔ فارسی آن گره می‌زند.
     *
     * - 100 -> "۲ صفر: صد"
     * - 1_000_000 -> "۶ صفر: میلیون"
     * - 1_000_000_000_000_000 -> "۱۵ صفر: کادریلیون"
     *
     * اعداد تک‌رقمی (شامل صفر مطلق) هیچ صفر معناداری ندارند، پس [SINGLE_DIGIT_LABEL]
     * برمی‌گردند و هرگز رشتهٔ «۰ صفر» ساخته نمی‌شود. علامت منفی در شمارش صفرها نقش ندارد.
     */
    fun zeroCountDescription(rialAmount: Long): String {
        val digitCount = digitCountOf(rialAmount)
        if (digitCount <= 1) return SINGLE_DIGIT_LABEL
        val zeroCount = digitCount - 1
        val scale = scaleWordFor(zeroCount)
        if (scale == UNSUPPORTED_SCALE_MARKER) return scale
        return "${toPersianDigits(zeroCount.toString())} صفر: $scale"
    }

    /**
     * کلید خالص میانبر صفر: به رقم‌های تایپ‌شدهٔ [currentDigits] تا [ZeroShortcut.zeroCount] صفر
     * می‌افزاید، اما فقط تا جایی که مقدار نتیجه از Long.MAX_VALUE عبور نکند.
     *
     * - ورودی تهی یا فقط صفر -> "" (بدون رقم معنادار، افزودن صفر بی‌معنا است)
     * - اگر خود رقم‌ها از Long.MAX_VALUE بزرگ‌تر باشند هیچ صفری افزوده نمی‌شود؛ رد کردن چنین
     *   ورودیای وظیفهٔ [parseAmount] است که null می‌دهد.
     */
    fun applyZeroShortcut(currentDigits: String, key: ZeroShortcut): String {
        val base = significantDigits(currentDigits)
        if (base.isEmpty() || !isWithinLongRange(base)) return base

        var result = base
        var appended = 0
        while (appended < key.zeroCount) {
            val candidate = result + '0'
            if (!isWithinLongRange(candidate)) break
            result = candidate
            appended++
        }
        return result
    }

    /** رقم‌های لاتین بدون صفرهای پیشرو؛ ارقام فارسی و عربی و هر کاراکتر دیگر حذف می‌شوند. */
    private fun significantDigits(input: String): String =
        toEnglishDigits(input).filter { it in '0'..'9' }.trimStart('0')

    /**
     * مقایسهٔ رشته‌ای برابر طول‌ها کافی است: همهٔ کاراکترها رقم‌اند، پس ترتیب لغوی همان
     * ترتیب عددی است و Long.MAX_VALUE بدون تبدیل عددی (و بدون سرریز) کنترل می‌شود.
     */
    private fun isWithinLongRange(digits: String): Boolean {
        if (digits.isEmpty()) return false
        if (digits.length < LONG_MAX_DIGITS.length) return true
        return digits.length == LONG_MAX_DIGITS.length && digits <= LONG_MAX_DIGITS
    }

    /** تعداد رقم‌های قدر مطلق، بدون negation که برای Long.MIN_VALUE سرریز می‌کند. */
    private fun digitCountOf(value: Long): Int {
        val magnitude = if (value < 0L) value.toString().substring(1) else value.toString()
        return magnitude.length
    }

    /**
     * تبدیل قطعی مبلغ ریال به تومان با خروجی ساختاریافته [ConversionResult].
     *
     * قواعد نگارش:
     * - ریال صفر: "صفر تومان تمام" / "صفر ریال تمام"
     * - باقیمانده ۵ ریال (زیر یک تومان): "نیم تومان (پنج ریال)"
     * - باقیمانده ۵ ریال (بیش از یک تومان): "نه و نیم تومان (نود و پنج ریال)"
     * - بدون باقیمانده: "[تومان] تومان تمام"
     * - سایر باقیمانده‌ها: "[تومان] تومان و [باقیمانده] ریال"
     */
    fun convertRialToToman(rial: Long): ConversionResult {
        require(rial >= 0L) { "Amount in Rials must be non-negative: $rial" }

        val tomanAmount = rial / 10L
        val remainderRial = rial % 10L

        val formattedRial = formatWithCommas(rial)
        val formattedToman = if (remainderRial == 0L) {
            formatWithCommas(tomanAmount)
        } else {
            "${formatWithCommas(tomanAmount)}.$remainderRial"
        }

        val rialWords = if (rial == 0L) {
            "صفر ریال تمام"
        } else {
            "${numberToPersianWords(rial)} ریال تمام"
        }

        val tomanWords = when {
            rial == 0L -> {
                "صفر تومان تمام"
            }
            tomanAmount == 0L && remainderRial == 5L -> {
                "نیم تومان (پنج ریال)"
            }
            tomanAmount > 0L && remainderRial == 5L -> {
                val tomanBaseWords = numberToPersianWords(tomanAmount)
                val rialFullWords = numberToPersianWords(rial)
                "$tomanBaseWords و نیم تومان ($rialFullWords ریال)"
            }
            remainderRial == 0L -> {
                "${numberToPersianWords(tomanAmount)} تومان تمام"
            }
            tomanAmount == 0L -> {
                "${numberToPersianWords(remainderRial)} ریال"
            }
            else -> {
                val tomanBaseWords = numberToPersianWords(tomanAmount)
                val remWords = numberToPersianWords(remainderRial)
                "$tomanBaseWords تومان و $remWords ریال"
            }
        }

        return ConversionResult(
            rialAmount = rial,
            tomanAmount = tomanAmount,
            remainderRial = remainderRial,
            tomanWords = tomanWords,
            rialWords = rialWords,
            formattedToman = formattedToman,
            formattedRial = formattedRial
        )
    }

    /**
     * استخراج و پارس عدد ۶۴ بیتی مبلغ از ورودی‌های متنی (انگلیسی، فارسی، عربی، همراه با برچسب یا ویرگول).
     * در صورت عدم وجود رقم معتبر یا سرریز عددی، مقدار null بازگردانده می‌شود.
     */
    fun parseAmount(input: String): Long? {
        if (input.isBlank()) return null

        val normalized = toEnglishDigits(input.trim())
        val clean = normalized
            .replace("ریال", "")
            .replace("تومان", "")
            .replace("Rls", "", ignoreCase = true)
            .replace("Rial", "", ignoreCase = true)
            .replace("IRR", "", ignoreCase = true)
            .replace(",", "")
            .replace("،", "")
            .replace(" ", "")
            .replace("\u00A0", "") // فاصله نشکن
            .replace("\u200C", "") // نیم‌فاصله
            .trim()

        if (clean.isEmpty()) return null

        val integerPart = if (clean.contains('.')) {
            val parts = clean.split('.')
            if (parts.isNotEmpty() && parts[0].isNotEmpty()) parts[0] else return null
        } else {
            clean
        }

        val filtered = buildString {
            for (i in integerPart.indices) {
                val ch = integerPart[i]
                if (ch.isDigit() || (ch == '-' && i == 0)) {
                    append(ch)
                }
            }
        }

        if (filtered.isEmpty() || filtered == "-") return null

        return try {
            filtered.toLong()
        } catch (e: NumberFormatException) {
            null
        }
    }
}
