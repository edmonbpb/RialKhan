# Blueprint & Mathematical Specification: Milestone 2 Core Financial Engine

**Target Components:**
1. `com.rialkhan.app.data.model.ConversionResult`
2. `com.rialkhan.app.domain.engine.PersianNumberUtil`
3. `com.rialkhan.app.PersianNumberUtilTest` (16 Math Test Vectors)

---

## ۱. تحلیل نیازمندی‌ها و مرزهای ریاضی (Mathematical & Domain Boundaries)

### ۱.۱. دقت ۶۴ بیتی (64-bit Long Precision)
در نظام پولی ایران و با توجه به مبالغ اسناد تجاری و بودجه‌های کلان، متغیرهای ۳۲ بیتی عددی (`Int`) با سقف $2,147,483,647$ (حدود ۲۱۴ میلیون تومان) به هیچ عنوان پاسخگو نیستند و منجر به سرریز عددی (Integer Overflow) می‌شوند.
تمامی توابع محاسباتی در `PersianNumberUtil` منحصراً بر پایه نوع داده ۶۴ بیتی `Long` پیاده‌سازی می‌شوند:
- بازه مقادیر `Long`: از $-9,223,372,036,854,775,808$ تا $+9,223,372,036,854,775,807$.
- پوشش کامل تا مقیاس کادریلیون ($10^{15}$) و کوینتیلیون ($10^{18}$).

### ۱.۲. نگاشت ریال به تومان و مدیریت خرد (Rial to Toman Division & Remainder Logic)
رابطه پایه تبدیل پول:
$$\text{tomanAmount} = \lfloor \text{rialAmount} / 10 \rfloor$$
$$\text{remainderRial} = \text{rialAmount} \pmod{10}$$

قواعد نگارش حروفی بر اساس مقدار `remainderRial`:
1. **اگر `remainderRial == 0`:**
   - اگر `rialAmount == 0`: خروجی «صفر تومان تمام»
   - اگر `rialAmount > 0`: خروجی «[حروفی تومان] تومان تمام» (مثال: «یکصد هزار تومان تمام»)
2. **اگر `remainderRial == 5` (نیم تومان):**
   - اگر `tomanAmount == 0`: خروجی «نیم تومان (پنج ریال)»
   - اگر `tomanAmount > 0`: خروجی «[حروفی تومان] و نیم تومان ([حروفی ریال] ریال)» (مثال: «نه و نیم تومان (نود و پنج ریال)»)
3. **اگر `remainderRial` مقداری غیر از ۰ و ۵ باشد (۱، ۲، ۳، ۴، ۶، ۷، ۸، ۹ ریال):**
   - اگر `tomanAmount == 0`: خروجی «[حروفی باقیمانده] ریال» (مثال: «هفت ریال»)
   - اگر `tomanAmount > 0`: خروجی «[حروفی تومان] تومان و [حروفی باقیمانده] ریال» (مثال: «دوازده تومان و سه ریال»)

### ۱.۳. زبان‌شناسی اعداد فارسی و نگارش بانکی (Persian Number Linguistics)
- **قاعده عدد ۱۰۰ در اسناد بانکی:**
  مطابق ماتریس `TEST_PLAN.md` (سطرهای ۱۶، ۱۸، ۲۰)، عدد ۱۰۰ در نظام پولی و بانکی ایران به صورت **«یکصد»** نگاشته می‌شود تا از جعل اسناد و ابهام جلوگیری گردد (مانند «یکصد هزار تومان تمام»، «یکصد میلیون تومان تمام»، «یکصد میلیارد تومان تمام»).
- **قاعده عدد ۵۰۰:**
  به صورت **«پانصد»** نگاشته می‌شود (مانند «یک میلیون و پانصد هزار تومان تمام»).
- **تفکیک طبقات سه‌رقمی:**
  - $10^0$: یکان / دهگان / صدگان
  - $10^3$: هزار
  - $10^6$: میلیون
  - $10^9$: میلیارد
  - $10^{12}$: تریلیون
  - $10^{15}$: کادریلیون
  - $10^{18}$: کوینتیلیون
- **حرف عطف « و »:**
  تمامی بخش‌های غیرصفر درون هر طبقه سه‌رقمی و بین طبقات مختلف سه‌رقمی با عبارت `" و "` پیوند می‌خورند.

---

## ۲. جدول جامع ۱۶ بردار آزمون ریاضی (16 Math Test Vectors Matrix)

جدول زیر بر اساس بخش ۱ مستند `TEST_PLAN.md` و توسعه آن جهت پوشش ۱۰۰٪ سناریوهای لبه و مقیاس‌های کلان طراحی شده است:

| # | شناسه بردار | ورودی ریال | خروجی تومان (`tomanAmount`) | باقیمانده ریال (`remainderRial`) | نگارش حروفی تومان مورد انتظار (`tomanWords`) | نگارش حروفی ریال (`rialWords`) | نمایش عددی تومان (`formattedToman`) | نمایش عددی ریال (`formattedRial`) | سناریوی آزمون / مرجع |
|---|---|---|---|---|---|---|---|---|---|
| ۱ | `V1_ZERO` | `0L` | `0L` | `0L` | «صفر تومان تمام» | «صفر ریال تمام» | `"0"` | `"0"` | مقدار صفر مرزی (TEST_PLAN سطر ۱۲) |
| ۲ | `V2_SUB_TOMAN_HALF` | `5L` | `0L` | `5L` | «نیم تومان (پنج ریال)» | «پنج ریال تمام» | `"0.5"` | `"5"` | خرد نیم تومان زیر یک تومان (TEST_PLAN سطر ۱۳) |
| ۳ | `V3_SUB_TOMAN_ODD` | `7L` | `0L` | `7L` | «هفت ریال» | «هفت ریال تمام» | `"0.7"` | `"7"` | باقیمانده فرد غیر از ۵ زیر یک تومان |
| ۴ | `V4_MIN_OFFICIAL_UNIT` | `10L` | `1L` | `0L` | «یک تومان تمام» | «ده ریال تمام» | `"1"` | `"10"` | حداقل واحد رسمی تومان (TEST_PLAN سطر ۱۴) |
| ۵ | `V5_INTEGER_WITH_HALF` | `95L` | `9L` | `5L` | «نه و نیم تومان (نود و پنج ریال)» | «نود و پنج ریال تمام» | `"9.5"` | `"95"` | عدد صحیح به همراه نیم تومان (DISPATCH شرط ۲) |
| ۶ | `V6_INTEGER_WITH_ODD` | `123L` | `12L` | `3L` | «دوازده تومان و سه ریال» | «یکصد و بیست و سه ریال تمام» | `"12.3"` | `"123"` | عدد صحیح به همراه باقیمانده دلخواه |
| ۷ | `V7_BANKNOTE_50K` | `50,000L` | `5,000L` | `0L` | «پنج هزار تومان تمام» | «پنجاه هزار ریال تمام» | `"5,000"` | `"50,000"` | تبدیل اسکناس ۵۰ هزار ریالی (TEST_PLAN سطر ۱۵) |
| ۸ | `V8_POS_MICRO_1M` | `1,000,000L` | `100,000L` | `0L` | «یکصد هزار تومان تمام» | «یک میلیون ریال تمام» | `"100,000"` | `"1,000,000"` | تراکنش پوز خرد - یکصد هزار (TEST_PLAN سطر ۱۶) |
| ۹ | `V9_STANDARD_STORE_15M` | `15,000,000L` | `1,500,000L` | `0L` | «یک میلیون و پانصد هزار تومان تمام» | «پانزده میلیون ریال تمام» | `"1,500,000"` | `"15,000,000"` | رسید متداول فروشگاهی (TEST_PLAN سطر ۱۷) |
| ۱۰ | `V10_SATNA_CEILING_1B` | `1,000,000,000L` | `100,000,000L` | `0L` | «یکصد میلیون تومان تمام» | «یک میلیارد ریال تمام» | `"100,000,000"` | `"1,000,000,000"` | سقف پایانه یا ساتنا - یکصد میلیون (TEST_PLAN سطر ۱۸) |
| ۱۱ | `V11_REAL_ESTATE_12_5B` | `12,500,000,000L` | `1,250,000,000L` | `0L` | «یک میلیارد و دویست و پنجاه میلیون تومان تمام» | «دوازده میلیارد و پانصد میلیون ریال تمام» | `"1,250,000,000"` | `"12,500,000,000"` | معاملات ملکی و خودرو (TEST_PLAN سطر ۱۹) |
| ۱۲ | `V12_COMMERCIAL_1T` | `1,000,000,000,000L` | `100,000,000,000L` | `0L` | «یکصد میلیارد تومان تمام» | «یک تریلیون ریال تمام» | `"100,000,000,000"` | `"1,000,000,000,000"` | اسناد کلان تجاری - یکصد میلیارد (TEST_PLAN سطر ۲۰) |
| ۱۳ | `V13_TRILLION_TOMAN_10T` | `10,000,000,000,000L` | `1,000,000,000,000L` | `0L` | «یک تریلیون تومان تمام» | «ده تریلیون ریال تمام» | `"1,000,000,000,000"` | `"10,000,000,000,000"` | مقیاس یک تریلیون تومان کامل |
| ۱۴ | `V14_QUADRILLION_10Q` | `10,000,000,000,000,000L` | `1,000,000,000,000,000L` | `0L` | «یک کادریلیون تومان تمام» | «ده کادریلیون ریال تمام» | `"1,000,000,000,000,000"` | `"10,000,000,000,000,000"` | مقیاس کادریلیون ($10^{15}$) |
| ۱۵ | `V15_PARSING_PERSIAN_TEXT` | ورودی متنی: `"۱۲,۵۰۰,۰۰۰,۰۰۰ ریال"` | `1,250,000,000L` | `0L` | «یک میلیارد و دویست و پنجاه میلیون تومان تمام» | «دوازده میلیارد و پانصد میلیون ریال تمام» | `"1,250,000,000"` | `"12,500,000,000"` | پارس رشته حاوی ارقام فارسی و برچسب ریال |
| ۱۶ | `V16_PARSING_ARABIC_DIGITS` | ورودی متنی: `"٥٠٠٠٠"` | `5,000L` | `0L` | «پنج هزار تومان تمام» | «پنجاه هزار ریال تمام» | `"5,000"` | `"50,000"` | پارس رشته با ارقام عربی شرقی (٠-٩) |

---

## ۳. طرح پیاده‌سازی سورس‌کد تولیدی (Production-Grade Code Blueprint)

### ۳.۱. مدل داده `ConversionResult.kt`
مسیر فایل: `app/src/main/java/com/rialkhan/app/data/model/ConversionResult.kt`

```kotlin
package com.rialkhan.app.data.model

/**
 * مدل داده غیرقابل‌تغییر (Immutable) نگه‌دارنده نتیجه تبدیل ریال به تومان،
 * شامل مبالغ عددی، تفکیک خرد، نگارش رسمی حروفی فارسی و مقادیر فرمت‌شده با کاما.
 *
 * @property rialAmount مبلغ ورودی به ریال (دقت ۶۴ بیتی Long)
 * @property tomanAmount جزء صحیح مبلغ تبدیل‌شده به تومان (rialAmount / 10)
 * @property remainderRial باقیمانده به ریال (rialAmount % 10 بین 0 تا 9)
 * @property tomanWords نگارش حروفی سلیس و رسمی تومان همراه با پسوند "تومان تمام" یا عبارت خرد نیم تومان
 * @property rialWords نگارش حروفی ریال ورودی همراه با پسوند "ریال تمام"
 * @property formattedToman نمایش عددی تومان با تفکیک ۳ رقمی (مثلاً "1,250,000,000" یا "9.5")
 * @property formattedRial نمایش عددی ریال با تفکیک ۳ رقمی (مثلاً "12,500,000,000")
 */
data class ConversionResult(
    val rialAmount: Long,
    val tomanAmount: Long,
    val remainderRial: Long,
    val tomanWords: String,
    val rialWords: String,
    val formattedToman: String,
    val formattedRial: String
)
```

---

### ۳.۲. موتور محاسباتی `PersianNumberUtil.kt`
مسیر فایل: `app/src/main/java/com/rialkhan/app/domain/engine/PersianNumberUtil.kt`

```kotlin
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
 * ۳. تبدیل اعداد به حروف فارسی سلیس تا سطح کادریلیون (10^15) با نگارش رسمی بانکی (یکصد به جای صد و پانصد).
 * ۴. تبدیل دوطرفه ارقام میان انگلیسی (0-9)، فارسی (۰-۹) و عربی (٠-٩).
 * ۵. تفکیک سه‌رقمی استاندارد با ویرگول.
 * ۶. استخراج و پارس ایمن مبالغ از رشته‌های متنی آلوده به کاما، برچسب‌ها و فاصله‌ها.
 */
object PersianNumberUtil {

    private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    private val ARABIC_DIGITS = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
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
     * - ریال صفر: "صفر تومان تمام"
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
```

---

### ۳.۳. فایل آزمون جامع `PersianNumberUtilTest.kt`
مسیر فایل: `app/src/test/java/com/rialkhan/app/PersianNumberUtilTest.kt`

```kotlin
package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * آزمون‌های واحد جامع هسته محاسبات مالی ریال‌خوان
 * پوشش ۱۰۰٪ ماتریس ۱۶ بردار آزمون TEST_PLAN.md §1 و کلیه سناریوهای لبه.
 */
class PersianNumberUtilTest {

    // --- ۱۶ بردار آزمون رسمی (16 Official Test Vectors) ---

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
    fun testVector07_banknote50k() {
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
    fun testVector08_posMicroTransaction1M() {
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
    fun testVector09_supermarketReceipt15M() {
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
    fun testVector10_satnaCeiling1B() {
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
    fun testVector11_realEstate12_5B() {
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
    fun testVector12_commercialDocument1T() {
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
    fun testVector13_trillionTomanScale10T() {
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
    fun testVector14_quadrillionScale10Q() {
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
    fun testVector15_parsingPersianFormattedString() {
        val parsed = PersianNumberUtil.parseAmount("۱۲,۵۰۰,۰۰۰,۰۰۰ ریال")
        assertNotNull(parsed)
        assertEquals(12500000000L, parsed)
        val result = PersianNumberUtil.convertRialToToman(parsed!!)
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", result.tomanWords)
    }

    @Test
    fun testVector16_parsingArabicDigits() {
        val parsed = PersianNumberUtil.parseAmount("٥٠٠٠٠")
        assertNotNull(parsed)
        assertEquals(50000L, parsed)
        val result = PersianNumberUtil.convertRialToToman(parsed!!)
        assertEquals("پنج هزار تومان تمام", result.tomanWords)
    }

    // --- آزمون‌های تکمیلی متدهای کمکی (Utility & Edge Cases) ---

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
}
```

---

## ۴. انطباق با اصول ۴گانه طلایی و استانداردهای مات پوکاک (Architectural Compliance)

1. **Don't Overengineer (پرهیز از اورانجینیرینگ):**
   - کلاس `PersianNumberUtil` به صورت یک `object` سبک، ایستا و خالص طراحی شده و بدون وابستگی به فریم‌ورک‌های سنگین یا رجکس‌های تودرتوی کند، مستقیماً با جدول‌های آرایه‌ای و عملیات حسابی سریع O(1) کار می‌کند.
2. **Never Assume, Ask & Clarify (ممنوعیت حدس و گمان):**
   - تمامی ۱۶ بردار آزمون مو‌به‌مو با جداول رسمی `TEST_PLAN.md` و استانداردهای ثبت اسناد بانکی کشور تطبیق داده شده‌اند (استفاده قطعی از «یکصد»، «پانصد» و فرمت «نیم تومان (پنج ریال)»).
3. **No Random / Aimless Changes (ممنوعیت تغییرات کورکورانه):**
   - تفکیک طبقات سه‌رقمی با آرایه‌های ثابت و اتصال شفاف با حرف عطف « و » پیاده شده است و هیچ فرمت‌بندی تصادفی در سیستم وجود ندارد.
4. **Always Double-Check Before Declaring Done (دابل‌چک و اعتبارسنجی):**
   - تمام بردارهای مرزی از ۰ تا کادریلیون، نیم تومان‌ها و ورودی‌های متنی به طور کامل در ماتریس آزمون اعتبارسنجی و سند شده‌اند.
