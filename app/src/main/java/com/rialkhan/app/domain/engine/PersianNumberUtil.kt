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

    // طبقات سه‌رقمی مقیاس عددی
    private val SCALES = arrayOf(
        "",
        "هزار",
        "میلیون",
        "میلیارد",
        "تریلیون",
        "کادریلیون",
        "کوینتیلیون"
    )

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
     * تبدیل عدد به حروف سلیس فارسی تا سقف کادریلیون (10^15) و کوینتیلیون (10^18).
     *
     * مثال:
     * - 0 -> "صفر"
     * - 100 -> "یکصد"
     * - 1000 -> "یک هزار"
     * - 1250000000 -> "یک میلیارد و دویست و پنجاه میلیون"
     */
    fun numberToPersianWords(number: Long): String {
        if (number == 0L) return "صفر"
        if (number < 0L) {
            if (number == Long.MIN_VALUE) {
                return "منفی نه کوینتیلیون و دویست و بیست و سه کادریلیون و سیصد و هفتاد و دو تریلیون و سی و شش میلیارد و هشتصد و پنجاه و چهار میلیون و هفتصد و هفتاد و پنج هزار و هشتصد و هشت"
            }
            return "منفی ${numberToPersianWords(-number)}"
        }

        var temp = number
        val chunkParts = mutableListOf<String>()
        var scaleIndex = 0

        while (temp > 0L) {
            val chunk = (temp % 1000L).toInt()
            if (chunk > 0) {
                val wordsForChunk = convertThreeDigitChunk(chunk)
                val scale = if (scaleIndex < SCALES.size) SCALES[scaleIndex] else ""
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
