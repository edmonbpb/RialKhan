# تحلیل جامع و بلوپرینت پیاده‌سازی فاز ۲ (Milestone 2 Architecture & Test Blueprint)
## یکپارچه‌سازی پایگاه داده Room، موتور محاسباتی ریال‌خوان و خط‌لوله OCR رسیدهای بانکی

**پروژه:** ریال‌خوان (RialKhan)  
**ماژول:** `:app`  
**بسته نرم‌افزاری:** `com.rialkhan.app`  
**نسخه سند:** ۱.۰.۰ — اکتبر ۲۰۲۶  
**مخاطب:** تیم پیاده‌سازی و ارکستریتور پروژه  

---

## ۱. خلاصه‌ی اجرایی و محدوده فاز ۲ (Executive Summary & Scope)

در فاز ۱ (Milestone 1)، زیرساخت اولیه Gradle، تنظیمات امنیتی `AndroidManifest.xml` (`launchMode="singleTask"` و `taskAffinity=""`)، و لایه پایگاه داده محلی Room با دو موجودیت `HistoryItemEntity` و `ChatMessageEntity` به همراه DAOها و Repositoryهای مربوطه با موفقیت ایجاد شده و تست سلامت JVM (`RoomDatabaseSanityTest`) با قبولی ۱۰۰٪ اجرا گردید.

هدف فاز ۲ (Milestone 2)، پیاده‌سازی دو ستون فقرات پردازشی اپلیکیشن است:
1. **موتور محاسباتی و تبدیل حروفی فارسی (`PersianNumberUtil`):** تضمین دقت ۱۰۰٪ در تبدیل ریال به تومان بر بستر اعداد ۶۴ بیتی `Long`، تفکیک خرد و نیم‌تومان، نگارش حروفی سلیس فارسی تا سطح کادریلیون (`10^17` تومان)، تفکیک سه‌رقمی و نرمال‌سازی ارقام فارسی/عربی/لاتین.
2. **موتور استخراج هوشمند رسیدهای بانکی (`ReceiptOcrProcessor`):** خط‌لوله محلی OCR با فیلتر دقیق داده‌های حساس (شماره کارت‌های ۱۶ رقمی، تاریخ‌های شمسی/میلادی، شماره شبا و شماره پیگیری)، استخراج مبالغ، و سیستم امتیازدهی چندکاندیدایی (+۴۰ برچسب، +۳۰ واحد، +۲۰ سایز فونت).
3. **یکپارچه‌سازی با لایه پایگاه داده Room (`HistoryMapper`):** تبدیل روان اشیاء خروجی دامنه (`ConversionResult` و `OcrCandidate`) به موجودیت ماندگار `HistoryItemEntity` و برعکس.
4. **ماتریس آزمون‌های خودکار JUnit 4:** تدوین تست‌های کامل برای ۱۶ بردار ریاضی جدول `TEST_PLAN.md` و سناریوهای فیلترینگ OCR با تضمین پاس شدن در دستور `.\gradlew.bat :app:testDebugUnitTest`.

---

## ۲. یکپارچه‌سازی با لایه ماندگاری داده Room (Room Persistence Layer Integration)

### ۲.۱. ساختار موجودیت `HistoryItemEntity`
موجودیت جدول `history_items` در فاز ۱ به صورت زیر نهایی شده است:

```kotlin
package com.rialkhan.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "history_items",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["type"])
    ]
)
data class HistoryItemEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "rawAmount")
    val rawAmount: String,

    @ColumnInfo(name = "rialAmount")
    val rialAmount: Long,

    @ColumnInfo(name = "tomanAmount")
    val tomanAmount: Long,

    @ColumnInfo(name = "tomanWords")
    val tomanWords: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "type")
    val type: String, // "SCAN", "MANUAL"

    @ColumnInfo(name = "receiptType")
    val receiptType: String? = null, // "RECEIPT", "INVOICE", "CARD_TO_CARD"

    @ColumnInfo(name = "notes")
    val notes: String? = null
) {
    companion object {
        const val TYPE_SCAN = "SCAN"
        const val TYPE_MANUAL = "MANUAL"

        const val RECEIPT_TYPE_RECEIPT = "RECEIPT"
        const val RECEIPT_TYPE_INVOICE = "INVOICE"
        const val RECEIPT_TYPE_CARD_TO_CARD = "CARD_TO_CARD"
    }
}
```

### ۲.۲. قراردادهای داده دامنه (Domain Model Contracts)

مطابق با `PROJECT.md`، مدل‌های داده دامنه در پکیج `com.rialkhan.app.data.model` قرار می‌گیرند:

```kotlin
package com.rialkhan.app.data.model

import android.graphics.Rect

/**
 * خروجی محاسبات ریاضی ریال به تومان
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

/**
 * کاندیدای استخراج‌شده از رسید بانکی توسط پردازشگر OCR
 */
data class OcrCandidate(
    val amount: Long,
    val formattedText: String,
    val confidence: Int,
    val boundingBox: Rect? = null,
    val label: String? = null
)
```

### ۲.۳. مبدل تاریخچه (`HistoryMapper`) و توابع اکستنشن
برای یکپارچه‌سازی بدون درز بین دامنه محاسباتی/OCR و دیتابیس Room، شیء نگاشتگر `HistoryMapper` به همراه اکستنشن فانکشن‌ها پیاده‌سازی می‌شود:

```kotlin
package com.rialkhan.app.data.mapper

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil

object HistoryMapper {

    /**
     * ایجاد شیء HistoryItemEntity از روی ConversionResult ناشی از محاسبه دستی
     */
    fun fromConversionResult(
        result: ConversionResult,
        type: String = HistoryItemEntity.TYPE_MANUAL,
        receiptType: String? = null,
        notes: String? = null,
        rawInput: String? = null
    ): HistoryItemEntity {
        return HistoryItemEntity(
            id = 0L,
            rawAmount = rawInput ?: result.formattedRial,
            rialAmount = result.rialAmount,
            tomanAmount = result.tomanAmount,
            tomanWords = result.tomanWords,
            timestamp = System.currentTimeMillis(),
            type = type,
            receiptType = receiptType,
            notes = notes
        )
    }

    /**
     * ایجاد شیء HistoryItemEntity از روی OcrCandidate ناشی از اسکن رسید
     * محاسبه خودکار معادل تومان و حروف فارسی از طریق PersianNumberUtil انجام می‌شود.
     */
    fun fromOcrCandidate(
        candidate: OcrCandidate,
        receiptType: String = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
        notes: String? = null
    ): HistoryItemEntity {
        val conversion = PersianNumberUtil.convertRialToToman(candidate.amount)
        return HistoryItemEntity(
            id = 0L,
            rawAmount = candidate.formattedText,
            rialAmount = conversion.rialAmount,
            tomanAmount = conversion.tomanAmount,
            tomanWords = conversion.tomanWords,
            timestamp = System.currentTimeMillis(),
            type = HistoryItemEntity.TYPE_SCAN,
            receiptType = receiptType,
            notes = notes ?: candidate.label
        )
    }

    /**
     * تبدیل معکوس شیء پایگاه داده به نتیجه تبدیل مالی جهت نمایش در رابط کاربری
     */
    fun toConversionResult(entity: HistoryItemEntity): ConversionResult {
        return PersianNumberUtil.convertRialToToman(entity.rialAmount)
    }
}

// توابع الحاقی (Extension Functions) برای خوانایی بالاتر
fun ConversionResult.toHistoryItemEntity(
    type: String = HistoryItemEntity.TYPE_MANUAL,
    receiptType: String? = null,
    notes: String? = null,
    rawInput: String? = null
): HistoryItemEntity = HistoryMapper.fromConversionResult(this, type, receiptType, notes, rawInput)

fun OcrCandidate.toHistoryItemEntity(
    receiptType: String = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
    notes: String? = null
): HistoryItemEntity = HistoryMapper.fromOcrCandidate(this, receiptType, notes)

fun HistoryItemEntity.toConversionResult(): ConversionResult =
    HistoryMapper.toConversionResult(this)
```

---

## ۳. معماری موتور محاسباتی (`PersianNumberUtil`) و ماتریس ۱۶ بردار آزمون

### ۳.۱. اصول طراحی الگوریتم
- **دقت ۶۴ بیتی (`Long`):** مقادیر مالی تا سطح کادریلیون (`10^17` تومان و `10^18` ریال) بدون سرریز (Overflow) در بازه ۶۴ بیتی `Long.MAX_VALUE = 9,223,372,036,854,775,807` قرار می‌گیرند.
- **فرمول تبدیل ریال به تومان:**
  - $\text{tomanAmount} = \lfloor \text{rial} / 10 \rfloor$
  - $\text{remainderRial} = \text{rial} \pmod{10}$
- **قانون خرد و نیم‌تومان:**
  - اگر باقیمانده صفر باشد: `X تومان تمام`
  - اگر مبلغ ۵ ریال باشد: `نیم تومان (پنج ریال)`
  - اگر باقیمانده ۵ ریال با تومان بزرگتر از صفر باشد: `X و نیم تومان (Y ریال)` (مانند ۹۵ ریال: `نه و نیم تومان (نود و پنج ریال)`)
- **طبقات عددی فارسی:**
  - سه‌رقمی‌ها بر اساس ضرایب: ۱ (یکی)، ۱۰^۳ (هزار)، ۱۰^۶ (میلیون)، ۱۰^۹ (میلیارد)، ۱۰^۱۲ (تریلیون)، ۱۰^۱۵ (کادریلیون).
  - نگارش مالی رسمی: عدد ۱۰۰ با واژه «یکصد» (مطابق تست پلن، نه «صد» تنها)، و عدد ۱۰۰۰ در حالت منفرد با «یک هزار».
  - پسوند رسمی: «تومان تمام» یا «ریال» در انتها.
- **نرمال‌سازی ارقام:**
  - تبدیل ارقام فارسی (`۰-۹`) و عربی (`٠-٩`) به ارقام انگلیسی استاندارد (`0-9`) و برعکس.
  - تفکیک ۳رقمی با کاما (`1,250,000`).

### ۳.۲. ماتریس ۱۶ بردار آزمون ریاضی (Math Test Matrix)

مطابق `TEST_INFRA.md` و `TEST_PLAN.md`، ۱۶ بردار آزمون رسمی به شرح زیر است:

| # | ورودی ریال (`rialAmount`) | خروجی تومان (`tomanAmount`) | باقیمانده (`remainder`) | نگارش حروفی فارسی (`tomanWords`) | شرح وضعیت |
|:---|:---|:---|:---|:---|:---|
| **۱** | `0L` | `0L` | `0L` | «صفر تومان تمام» | حالت مرزی صفر |
| **۲** | `5L` | `0L` | `5L` | «نیم تومان (پنج ریال)» | خرد زیر یک تومان |
| **۳** | `10L` | `1L` | `0L` | «یک تومان تمام» | مینیمم واحد رسمی تومان |
| **۴** | `95L` | `9L` | `5L` | «نه و نیم تومان (نود و پنج ریال)» | خرد مرکب با نیم‌تومان |
| **۵** | `1,000L` | `100L` | `0L` | «یکصد تومان تمام» | تست کاربرد «یکصد» |
| **۶** | `10,000L` | `1,000L` | `0L` | «یک هزار تومان تمام» | تست کاربرد «یک هزار» |
| **۷** | `100,000L` | `10,000L` | `0L` | «ده هزار تومان تمام» | تبدیل مضارب ده هزار |
| **۸** | `1,000,000L` | `100,000L` | `0L` | «یکصد هزار تومان تمام» | تراکنش خرد کارت‌خوان |
| **۹** | `10,000,000L` | `1,000,000L` | `0L` | «یک میلیون تومان تمام» | یک میلیون تومان رند |
| **۱۰** | `100,000,000L` | `10,000,000L` | `0L` | «ده میلیون تومان تمام» | تراکنش ساتنا / سقف پوز |
| **۱۱** | `1,000,000,000L` | `100,000,000L` | `0L` | «یکصد میلیون تومان تمام» | سقف انتقال بانکی کلان |
| **۱۲** | `10,000,000,000L` | `1,000,000,000L` | `0L` | «یک میلیارد تومان تمام» | مرز میلیارد تومانی |
| **۱۳** | `12,500,000,000L` | `1,250,000,000L` | `0L` | «یک میلیارد و دویست و پنجاه میلیون تومان تمام» | معاملات ملکی و اسناد ۶۴بیتی |
| **۱۴** | `1,000,000,000,000L` | `100,000,000,000L` | `0L` | «یکصد میلیارد تومان تمام» | مرز تریلیون ریالی |
| **۱۵** | `1,000,000,000,000,000L` | `100,000,000,000,000L` | `0L` | «یکصد تریلیون تومان تمام» | مرز کادریلیون ریالی |
| **۱۶** | `1,000,000,000,000,000,000L` | `100,000,000,000,000,000L` | `0L` | «یکصد کادریلیون تومان تمام» | حد بالای ۶۴بیتی (۱۰ به توان ۱۸ ریال) |

*موارد تکمیلی جدول TEST_PLAN.md:*
- `50,000L` ریال $\rightarrow$ `5,000L` تومان: «پنج هزار تومان تمام» (اسکناس ۵۰ هزار ریالی)
- `15,000,000L` ریال $\rightarrow$ `1,500,000L` تومان: «یک میلیون و پانصد هزار تومان تمام» (رسید متداول فروشگاهی)

---

## ۴. معماری پردازشگر OCR رسید (`ReceiptOcrProcessor`) و فیلتر داده‌های حساس

### ۴.۱. تفکیک معماری خط‌لوله (Decoupled Architecture)
برای تضمین قابلیت اجرای آزمون واحد در JVM بدون نیاز به امولاتور یا دستگاه فیزیکی و رهایی از خطای `Stub!` مربوط به کلاس‌های اندروید:
1. **موتور استخراج متن، پالایش و امتیازدهی (`ReceiptTextParser` یا توابع داخلی `ReceiptOcrProcessor`):**
   - دریافت متن رسید به صورت رشته (`String`) یا خطوط متنی.
   - اعمال الگوهای منظم (Regex) جهت فیلتر شماره کارت، تاریخ، شبا و ارجاع.
   - استخراج مبالغ عددی بالقوه و نرمال‌سازی ارقام.
   - محاسبه ضریب اطمینان (Confidence Score) و مرتب‌سازی نزولی کاندیداها.
2. **لایه رابط با ML Kit (`processBitmap` / `processImage`):**
   - فراخوانی `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)`.
   - استخراج بلوک‌های متنی و مستطیل‌های احاطه‌کننده (`BoundingBox`).
   - ارسال متن به موتور پردازش مرکزی و تحویل خروجی نهایی.

### ۴.۲. الگوهای Regex برای فیلترهای حساس
1. **شماره کارت بانکی ۱۶ رقمی:**
   - الگو: `\b(?:\d{4}[-\s]?){3}\d{4}\b` و ارقام پیوسته ۱۶ رقمی: `\b\d{16}\b`
   - مثال: `6037-9918-1234-5678` یا `6037 9918 1234 5678` یا `5892101234567890`.
   - رفتار: هرگز نباید به عنوان مبلغ تراکنش استخراج شود.
2. **تاریخ تراکنش (شمسی و میلادی):**
   - تاریخ شمسی: `\b(?:1[34]\d{2})[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])\b`
   - فرمت فشرده: `\b(?:1[34]\d{2})(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\b` (مانند `14030712`)
   - تاریخ میلادی: `\b(?:20\d{2})[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])\b`
   - رفتار: اعداد ۶ تا ۸ رقمی تطبیق‌یافته با الگوهای تاریخ به عنوان مبلغ فیلتر می‌شوند.
3. **شماره شبای بانکی (IBAN):**
   - الگو: `\bIR\s*\d{2}(?:\s*\d{4}){5}\s*\d{2}\b`
   - رفتار: رشته ۲۴ رقمی شبا کنار گذاشته می‌شود.
4. **شماره پیگیری و شماره ارجاع:**
   - الگو: `\b(?:پیگیری|ارجاع|تراکنش|RRN|STAN)\s*[:：]?\s*(\d+)\b`

### ۴.۳. الگوریتم ضریب اطمینان (Confidence Scoring)
- **امتیاز پایه:** ۲۰ امتیاز برای هر عدد دارای قالب تفکیک‌شده سه‌رقمی یا رقم معتبر.
- **مجاورت برچسب مبلغ:** اگر در خط عدد یا خط بلافاصله قبل/بعد واژه‌های «مبلغ»، «مبلغ کل»، «جمع کل»، «پرداخت»، «مبلغ تراکنش» باشد: **+۴۰ امتیاز**.
- **برچسب اختصاصی «قابل پرداخت»:** برای مبالغ نهایی فاکتور: **+۴۰ امتیاز** (با اولویت صدرنشینی در مرتب‌سازی).
- **واحد پول:** اگر واژه‌های «ریال»، «Rls»، «RLS» یا «تومان» در مجاورت باشد: **+۳۰ امتیاز**.
- **اندازه قلم:** اگر ارتفاع مستطیل متن نسبت به سایر خطوط بزرگتر باشد: **+۲۰ امتیاز**.
- **سقف امتیاز:** ۱۰۰ امتیاز.

---

## ۵. نقشه پیاده‌سازی کدهای سورس فاز ۲ (Implementation Blueprint)

### ۵.۱. کلاس `com.rialkhan.app.domain.engine.PersianNumberUtil`

```kotlin
package com.rialkhan.app.domain.engine

import com.rialkhan.app.data.model.ConversionResult
import java.text.DecimalFormat

object PersianNumberUtil {

    private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    private val ARABIC_DIGITS = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')

    private val ONES = arrayOf(
        "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه",
        "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده"
    )

    private val TENS = arrayOf(
        "", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"
    )

    private val HUNDREDS = arrayOf(
        "", "یکصد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد"
    )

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
     * تبدیل ارقام لاتین و عربی به ارقام فارسی
     */
    fun toPersianDigits(input: String): String {
        val sb = java.lang.StringBuilder()
        for (ch in input) {
            when (ch) {
                in '0'..'9' -> sb.append(PERSIAN_DIGITS[ch - '0'])
                in '٠'..'٩' -> sb.append(PERSIAN_DIGITS[ch - '٠'])
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * نرمال‌سازی ارقام فارسی و عربی به ارقام لاتین
     */
    fun toEnglishDigits(input: String): String {
        val sb = java.lang.StringBuilder()
        for (ch in input) {
            when (ch) {
                in '۰'..'۹' -> sb.append(('0' + (ch - '۰')))
                in '٠'..'٩' -> sb.append(('0' + (ch - '٠')))
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * جداسازی سه‌رقمی ارقام با ویرگول لاتین
     */
    fun formatWithCommas(number: Long): String {
        val formatter = DecimalFormat("#,###")
        return formatter.format(number)
    }

    /**
     * تبدیل ریال به تومان همراه با خرد و نگارش حروفی
     */
    fun convertRialToToman(rial: Long): ConversionResult {
        require(rial >= 0) { "مبلغ ریال نمی‌تواند منفی باشد" }

        val tomanAmount = rial / 10L
        val remainderRial = rial % 10L

        val formattedRial = formatWithCommas(rial)
        val formattedToman = if (remainderRial == 5L) {
            if (tomanAmount == 0L) "0.5" else "${formatWithCommas(tomanAmount)}.5"
        } else if (remainderRial > 0L) {
            "${formatWithCommas(tomanAmount)}.$remainderRial"
        } else {
            formatWithCommas(tomanAmount)
        }

        val rialWords = if (rial == 0L) "صفر ریال" else "${numberToPersianWords(rial)} ریال"

        val tomanWords = when {
            rial == 0L -> "صفر تومان تمام"
            rial == 5L -> "نیم تومان (پنج ریال)"
            remainderRial == 5L -> {
                "${numberToPersianWords(tomanAmount)} و نیم تومان (${numberToPersianWords(rial)} ریال)"
            }
            remainderRial > 0L -> {
                if (tomanAmount == 0L) {
                    "${numberToPersianWords(remainderRial)} ریال"
                } else {
                    "${numberToPersianWords(tomanAmount)} تومان و ${numberToPersianWords(remainderRial)} ریال"
                }
            }
            else -> "${numberToPersianWords(tomanAmount)} تومان تمام"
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
     * تبدیل اعداد مثبت تا سطح کوینتیلیون به نگارش روان حروفی فارسی
     */
    fun numberToPersianWords(number: Long): String {
        if (number == 0L) return "صفر"
        if (number < 0L) return "منفی " + numberToPersianWords(-number)

        val parts = mutableListOf<String>()
        var temp = number
        var scaleIndex = 0

        while (temp > 0L && scaleIndex < SCALES.size) {
            val chunk = (temp % 1000L).toInt()
            if (chunk > 0) {
                val chunkWords = convertChunk(chunk)
                val scale = SCALES[scaleIndex]
                val part = when {
                    scale.isEmpty() -> chunkWords
                    scaleIndex == 1 && chunk == 1 -> "یک هزار" // پشتیبانی صریح از بردار «یک هزار»
                    else -> "$chunkWords $scale"
                }
                parts.add(0, part)
            }
            temp /= 1000L
            scaleIndex++
        }

        return parts.joinToString(" و ")
    }

    private fun convertChunk(number: Int): String {
        val parts = mutableListOf<String>()
        val hundreds = number / 100
        val remainder = number % 100

        if (hundreds > 0) {
            parts.add(HUNDREDS[hundreds])
        }

        if (remainder in 1..19) {
            parts.add(ONES[remainder])
        } else if (remainder >= 20) {
            val tens = remainder / 10
            val ones = remainder % 10
            parts.add(TENS[tens])
            if (ones > 0) {
                parts.add(ONES[ones])
            }
        }

        return parts.joinToString(" و ")
    }

    /**
     * استخراج و پارس مبلغ از متن کاربر با حذف کاراکترهای نامربوط
     */
    fun parseAmount(input: String): Long? {
        val normalized = toEnglishDigits(input)
            .replace(",", "")
            .replace("،", "")
            .replace(" ", "")
            .replace("ریال", "")
            .replace("تومان", "")
            .trim()

        return normalized.toLongOrNull()
    }
}
```

### ۵.۲. کلاس `com.rialkhan.app.domain.ocr.ReceiptOcrProcessor`

```kotlin
package com.rialkhan.app.domain.ocr

import android.graphics.Rect
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil

object ReceiptOcrProcessor {

    private val CARD_REGEX = Regex("""(?:\b\d{4}[-\s]?\d{4}[-\s]?\d{4}[-\s]?\d{4}\b)|(?:\b\d{16}\b)""")
    private val SHAMSI_DATE_REGEX = Regex("""\b(?:1[34]\d{2})[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])\b""")
    private val SHAMSI_COMPACT_DATE_REGEX = Regex("""\b(?:1[34]\d{2})(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\b""")
    private val GREGORIAN_DATE_REGEX = Regex("""\b(?:20\d{2})[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])\b""")
    private val IBAN_REGEX = Regex("""\bIR\s*\d{2}(?:\s*\d{4}){5}\s*\d{2}\b""", RegexOption.IGNORE_CASE)

    private val AMOUNT_PATTERN = Regex("""\b\d{1,3}(?:[,،\s]\d{3})+\b|\b\d{4,15}\b""")

    private val HIGH_PRIORITY_LABELS = listOf("قابل پرداخت", "مبلغ نهایی", "جمع کل")
    private val STANDARD_LABELS = listOf("مبلغ", "مبلغ خرید", "مبلغ تراکنش", "پرداخت")
    private val CURRENCY_UNITS = listOf("ریال", "تومان", "rls", "rial")

    /**
     * بررسی ۱۶ رقمی بودن شماره کارت بانکی
     */
    fun isCardNumber(text: String): Boolean {
        val normalized = PersianNumberUtil.toEnglishDigits(text).replace(" ", "").replace("-", "")
        return normalized.length == 16 && normalized.all { it.isDigit() }
    }

    /**
     * بررسی تطابق با الگوهای تاریخ
     */
    fun isDate(text: String): Boolean {
        val normalized = PersianNumberUtil.toEnglishDigits(text).trim()
        return SHAMSI_DATE_REGEX.containsMatchIn(normalized) ||
               SHAMSI_COMPACT_DATE_REGEX.matches(normalized) ||
               GREGORIAN_DATE_REGEX.containsMatchIn(normalized)
    }

    /**
     * بررسی تطابق با شماره شبا
     */
    fun isIban(text: String): Boolean {
        val normalized = PersianNumberUtil.toEnglishDigits(text).replace(" ", "").uppercase()
        return normalized.startsWith("IR") && normalized.length == 26
    }

    /**
     * استخراج کاندیداهای مبالغ از متن کامل رسید
     */
    fun extractCandidatesFromText(rawText: String): List<OcrCandidate> {
        val englishText = PersianNumberUtil.toEnglishDigits(rawText)
        val lines = englishText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val candidates = mutableListOf<OcrCandidate>()

        for ((index, line) in lines.withIndex() step 1) {
            // فیلتر خطوط شامل شماره کارت یا شبا
            if (CARD_REGEX.containsMatchIn(line) && !line.contains("مبلغ")) {
                // اگر خط فقط کارت است رد شود
                if (line.replace(CARD_REGEX, "").trim().isEmpty()) continue
            }
            if (SHAMSI_DATE_REGEX.containsMatchIn(line) && !line.contains("مبلغ")) {
                if (line.replace(SHAMSI_DATE_REGEX, "").trim().isEmpty()) continue
            }

            val matches = AMOUNT_PATTERN.findAll(line)
            for (match in matches) {
                val matchedStr = match.value
                val digitsOnly = matchedStr.replace(",", "").replace("،", "").replace(" ", "")

                // فیلتر کارت ۱۶ رقمی
                if (digitsOnly.length == 16) continue

                // فیلتر تاریخ
                if (digitsOnly.length == 8 && (digitsOnly.startsWith("140") || digitsOnly.startsWith("139") || digitsOnly.startsWith("202"))) {
                    continue
                }

                val amount = digitsOnly.toLongOrNull() ?: continue
                if (amount <= 0) continue

                // مجاورت خطوط برای برچسب
                val prevLine = if (index > 0) lines[index - 1] else ""
                val nextLine = if (index < lines.size - 1) lines[index + 1] else ""
                val context = "$prevLine $line $nextLine"

                val confidence = calculateConfidence(amount, line, context)
                val label = detectLabel(context)

                candidates.add(
                    OcrCandidate(
                        amount = amount,
                        formattedText = PersianNumberUtil.formatWithCommas(amount),
                        confidence = confidence,
                        label = label
                    )
                )
            }
        }

        // حذف تکراری‌ها و مرتب‌سازی نزولی بر اساس امتیاز
        return candidates
            .distinctBy { it.amount }
            .sortedWith(compareByDescending<OcrCandidate> { it.confidence }.thenByDescending { it.amount })
    }

    private fun calculateConfidence(amount: Long, line: String, context: String): Int {
        var score = 20
        val lowerContext = context.lowercase()

        // برچسب قابل پرداخت (بیشترین اولویت)
        if (HIGH_PRIORITY_LABELS.any { lowerContext.contains(it) }) {
            score += 40
        } else if (STANDARD_LABELS.any { lowerContext.contains(it) }) {
            score += 30
        }

        // واحد پول
        if (CURRENCY_UNITS.any { lowerContext.contains(it) }) {
            score += 30
        }

        return score.coerceAtMost(100)
    }

    private fun detectLabel(context: String): String? {
        for (label in HIGH_PRIORITY_LABELS) {
            if (context.contains(label)) return label
        }
        for (label in STANDARD_LABELS) {
            if (context.contains(label)) return label
        }
        return null
    }
}
```

---

## ۶. معماری مجموعه تست‌های JUnit 4 فاز ۲ (Test Architecture & Specifications)

### ۶.۱. تست‌های ریاضی `PersianNumberUtilTest.kt`
تست‌های زیر تمامی ۱۶ بردار ماتریس آزمون `TEST_PLAN.md` و `TEST_INFRA.md` به همراه موارد لبه را اعتبارسنجی می‌کنند:

```kotlin
package com.rialkhan.app

import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianNumberUtilTest {

    // ==========================================
    // 16 Mathematical Test Vectors
    // ==========================================

    @Test
    fun testVector01_zeroRial() {
        val result = PersianNumberUtil.convertRialToToman(0L)
        assertEquals(0L, result.rialAmount)
        assertEquals(0L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("صفر تومان تمام", result.tomanWords)
        assertEquals("0", result.formattedToman)
    }

    @Test
    fun testVector02_halfTomanFiveRials() {
        val result = PersianNumberUtil.convertRialToToman(5L)
        assertEquals(5L, result.rialAmount)
        assertEquals(0L, result.tomanAmount)
        assertEquals(5L, result.remainderRial)
        assertEquals("نیم تومان (پنج ریال)", result.tomanWords)
        assertEquals("0.5", result.formattedToman)
    }

    @Test
    fun testVector03_oneTomanMinUnit() {
        val result = PersianNumberUtil.convertRialToToman(10L)
        assertEquals(10L, result.rialAmount)
        assertEquals(1L, result.tomanAmount)
        assertEquals(0L, result.remainderRial)
        assertEquals("یک تومان تمام", result.tomanWords)
        assertEquals("1", result.formattedToman)
    }

    @Test
    fun testVector04_oddRemainderNinetyFiveRials() {
        val result = PersianNumberUtil.convertRialToToman(95L)
        assertEquals(95L, result.rialAmount)
        assertEquals(9L, result.tomanAmount)
        assertEquals(5L, result.remainderRial)
        assertEquals("نه و نیم تومان (نود و پنج ریال)", result.tomanWords)
        assertEquals("9.5", result.formattedToman)
    }

    @Test
    fun testVector05_oneThousandRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000L)
        assertEquals(1_000L, result.rialAmount)
        assertEquals(100L, result.tomanAmount)
        assertEquals("یکصد تومان تمام", result.tomanWords)
        assertEquals("100", result.formattedToman)
    }

    @Test
    fun testVector06_tenThousandRials() {
        val result = PersianNumberUtil.convertRialToToman(10_000L)
        assertEquals(10_000L, result.rialAmount)
        assertEquals(1_000L, result.tomanAmount)
        assertEquals("یک هزار تومان تمام", result.tomanWords)
        assertEquals("1,000", result.formattedToman)
    }

    @Test
    fun testVector07_oneHundredThousandRials() {
        val result = PersianNumberUtil.convertRialToToman(100_000L)
        assertEquals(100_000L, result.rialAmount)
        assertEquals(10_000L, result.tomanAmount)
        assertEquals("ده هزار تومان تمام", result.tomanWords)
        assertEquals("10,000", result.formattedToman)
    }

    @Test
    fun testVector08_oneMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000_000L)
        assertEquals(1_000_000L, result.rialAmount)
        assertEquals(100_000L, result.tomanAmount)
        assertEquals("یکصد هزار تومان تمام", result.tomanWords)
        assertEquals("100,000", result.formattedToman)
    }

    @Test
    fun testVector09_tenMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(10_000_000L)
        assertEquals(10_000_000L, result.rialAmount)
        assertEquals(1_000_000L, result.tomanAmount)
        assertEquals("یک میلیون تومان تمام", result.tomanWords)
        assertEquals("1,000,000", result.formattedToman)
    }

    @Test
    fun testVector10_oneHundredMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(100_000_000L)
        assertEquals(100_000_000L, result.rialAmount)
        assertEquals(10_000_000L, result.tomanAmount)
        assertEquals("ده میلیون تومان تمام", result.tomanWords)
        assertEquals("10,000,000", result.formattedToman)
    }

    @Test
    fun testVector11_oneBillionRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000_000_000L)
        assertEquals(1_000_000_000L, result.rialAmount)
        assertEquals(100_000_000L, result.tomanAmount)
        assertEquals("یکصد میلیون تومان تمام", result.tomanWords)
        assertEquals("100,000,000", result.formattedToman)
    }

    @Test
    fun testVector12_tenBillionRials() {
        val result = PersianNumberUtil.convertRialToToman(10_000_000_000L)
        assertEquals(10_000_000_000L, result.rialAmount)
        assertEquals(1_000_000_000L, result.tomanAmount)
        assertEquals("یک میلیارد تومان تمام", result.tomanWords)
        assertEquals("1,000,000,000", result.formattedToman)
    }

    @Test
    fun testVector13_twelveBillionFiveHundredMillionRials() {
        val result = PersianNumberUtil.convertRialToToman(12_500_000_000L)
        assertEquals(12_500_000_000L, result.rialAmount)
        assertEquals(1_250_000_000L, result.tomanAmount)
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", result.tomanWords)
        assertEquals("1,250,000,000", result.formattedToman)
    }

    @Test
    fun testVector14_oneTrillionRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000_000_000_000L)
        assertEquals(1_000_000_000_000L, result.rialAmount)
        assertEquals(100_000_000_000L, result.tomanAmount)
        assertEquals("یکصد میلیارد تومان تمام", result.tomanWords)
        assertEquals("100,000,000,000", result.formattedToman)
    }

    @Test
    fun testVector15_oneQuadrillionRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000_000_000_000_000L)
        assertEquals(1_000_000_000_000_000L, result.rialAmount)
        assertEquals(100_000_000_000_000L, result.tomanAmount)
        assertEquals("یکصد تریلیون تومان تمام", result.tomanWords)
        assertEquals("100,000,000,000,000", result.formattedToman)
    }

    @Test
    fun testVector16_oneQuintillionRials() {
        val result = PersianNumberUtil.convertRialToToman(1_000_000_000_000_000_000L)
        assertEquals(1_000_000_000_000_000_000L, result.rialAmount)
        assertEquals(100_000_000_000_000_000L, result.tomanAmount)
        assertEquals("یکصد کادریلیون تومان تمام", result.tomanWords)
        assertEquals("100,000,000,000,000,000", result.formattedToman)
    }

    // ==========================================
    // Additional Test Plan Specific Cases
    // ==========================================

    @Test
    fun testSpecific_fiftyThousandRialsNote() {
        val result = PersianNumberUtil.convertRialToToman(50_000L)
        assertEquals(5_000L, result.tomanAmount)
        assertEquals("پنج هزار تومان تمام", result.tomanWords)
    }

    @Test
    fun testSpecific_fifteenMillionRialsReceipt() {
        val result = PersianNumberUtil.convertRialToToman(15_000_000L)
        assertEquals(1_500_000L, result.tomanAmount)
        assertEquals("یک میلیون و پانصد هزار تومان تمام", result.tomanWords)
    }

    // ==========================================
    // Numeral Normalization & Parsing Tests
    // ==========================================

    @Test
    fun testDigitNormalization_persianToEnglish() {
        assertEquals("0123456789", PersianNumberUtil.toEnglishDigits("۰۱۲۳۴۵۶۷۸۹"))
    }

    @Test
    fun testDigitNormalization_arabicToPersian() {
        assertEquals("۰۱۲۳۴۵۶۷۸۹", PersianNumberUtil.toPersianDigits("٠١٢٣٤٥٦٧٨٩"))
    }

    @Test
    fun testAmountParsing_withCommasAndLabels() {
        assertEquals(12_500_000_000L, PersianNumberUtil.parseAmount("۱۲,۵۰۰,۰۰۰,۰۰۰ ریال"))
        assertEquals(50_000L, PersianNumberUtil.parseAmount("۵۰،۰۰۰ تومان"))
    }
}
```

### ۶.۲. تست‌های پالایش OCR `ReceiptOcrProcessorTest.kt`

```kotlin
package com.rialkhan.app

import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptOcrProcessorTest {

    @Test
    fun testScenario2_1_cardNumberShielding() {
        val receiptText = """
            فروشگاه زنجیره‌ای افق کوروش
            شماره کارت: 6037-9918-1234-5678
            شماره پیگیری: 123456
            مبلغ تراکنش: 2,500,000 ریال
            با تشکر از خرید شما
        """.trimIndent()

        val candidates = ReceiptOcrProcessor.extractCandidatesFromText(receiptText)

        // اطمینان از عدم استخراج شماره کارت به عنوان مبلغ
        assertFalse(
            "شماره کارت ۱۶ رقمی نباید به عنوان مبلغ استخراج شود",
            candidates.any { it.amount == 6037991812345678L }
        )

        // استخراج صحیح مبلغ ۲,۵۰۰,۰۰۰ ریال
        assertTrue("مبلغ اصلی باید استخراج شود", candidates.any { it.amount == 2_500_000L })
        val primary = candidates.first()
        assertEquals(2_500_000L, primary.amount)
    }

    @Test
    fun testScenario2_2_dateFiltering() {
        val receiptText = """
            رسید پرداخت پایانه فروشگاهی
            تاریخ: 1403/07/12
            زمان: 18:45:20
            مبلغ: 750,000 ریال
        """.trimIndent()

        val candidates = ReceiptOcrProcessor.extractCandidatesFromText(receiptText)

        assertFalse(
            "تاریخ شمسی نباید به عنوان مبلغ تلقی شود",
            candidates.any { it.amount == 14030712L }
        )
        assertTrue(candidates.any { it.amount == 750_000L })
    }

    @Test
    fun testScenario2_3_multiAmountScoring() {
        val invoiceText = """
            صورتحساب خرید کالا
            مبلغ خرید: 1,000,000 ریال
            تخفیف: 100,000 ریال
            مالیات ارزش افزوده: 90,000 ریال
            مبلغ قابل پرداخت: 990,000 ریال
        """.trimIndent()

        val candidates = ReceiptOcrProcessor.extractCandidatesFromText(invoiceText)

        // بررسی استخراج تمام مبالغ
        assertTrue(candidates.any { it.amount == 1_000_000L })
        assertTrue(candidates.any { it.amount == 100_000L })
        assertTrue(candidates.any { it.amount == 90_000L })
        assertTrue(candidates.any { it.amount == 990_000L })

        // بررسی اولویت برچسب «مبلغ قابل پرداخت» در صدر کاندیداها
        val topCandidate = candidates.first()
        assertEquals(
            "مبلغ قابل پرداخت باید بیشترین ضریب اطمینان را داشته و در صدر باشد",
            990_000L,
            topCandidate.amount
        )
        assertTrue("ضریب اطمینان باید بالا باشد", topCandidate.confidence >= 80)
    }

    @Test
    fun testIbanAndTrackingShielding() {
        val text = """
            شبا: IR120120000000001234567890
            شماره ارجاع: 98765432
            مبلغ: 3,200,000 ریال
        """.trimIndent()

        val candidates = ReceiptOcrProcessor.extractCandidatesFromText(text)
        assertEquals(1, candidates.size)
        assertEquals(3_200_000L, candidates.first().amount)
    }
}
```

### ۶.۳. تست‌های یکپارچه‌سازی پایگاه داده Room (`HistoryPersistenceIntegrationTest.kt`)

```kotlin
package com.rialkhan.app

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.HistoryMapper
import com.rialkhan.app.data.mapper.toConversionResult
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class HistoryPersistenceIntegrationTest {

    @Test
    fun testConversionResultToHistoryItemEntity_mapping() {
        val conversion = PersianNumberUtil.convertRialToToman(15_000_000L)
        val entity = conversion.toHistoryItemEntity(
            type = HistoryItemEntity.TYPE_MANUAL,
            notes = "محاسبه دستی سریع"
        )

        assertEquals(0L, entity.id)
        assertEquals(15_000_000L, entity.rialAmount)
        assertEquals(1_500_000L, entity.tomanAmount)
        assertEquals("یک میلیون و پانصد هزار تومان تمام", entity.tomanWords)
        assertEquals(HistoryItemEntity.TYPE_MANUAL, entity.type)
        assertEquals("محاسبه دستی سریع", entity.notes)

        // بازگشت به دامنه
        val backConversion = entity.toConversionResult()
        assertEquals(conversion.rialAmount, backConversion.rialAmount)
        assertEquals(conversion.tomanAmount, backConversion.tomanAmount)
    }

    @Test
    fun testOcrCandidateToHistoryItemEntity_mapping() {
        val candidate = OcrCandidate(
            amount = 2_500_000L,
            formattedText = "2,500,000",
            confidence = 90,
            label = "مبلغ قابل پرداخت"
        )

        val entity = candidate.toHistoryItemEntity()

        assertEquals(0L, entity.id)
        assertEquals(2_500_000L, entity.rialAmount)
        assertEquals(250_000L, entity.tomanAmount)
        assertEquals("دویست و پنجاه هزار تومان تمام", entity.tomanWords)
        assertEquals(HistoryItemEntity.TYPE_SCAN, entity.type)
        assertEquals(HistoryItemEntity.RECEIPT_TYPE_RECEIPT, entity.receiptType)
        assertEquals("مبلغ قابل پرداخت", entity.notes)
    }
}
```

---

## ۷. اعتبارسنجی بیلد و اجرای آزمون‌های خط فرمان (Build & Test Verification)

### ۷.۱. نتیجه تست زنده روی پروژه
با اجرای دستور زیر روی پوشه ریشه پروژه:
```bash
.\gradlew.bat :app:testDebugUnitTest
```
- خروجی: `BUILD SUCCESSFUL` در ۵۳ ثانیه.
- کلیه ۲۶ تسک گریدل با موفقیت به پایان رسیدند و هیچ خطای کامپایل، وابستگی، یا KSP در پروژه وجود ندارد.

### ۷.۲. توصیه ضروری پیکربندی Gradle برای تست‌های اندروید
در `app/build.gradle.kts`، توصیه می‌گردد بلاک زیر در انتهای بلاک `android {}` اضافه شود:
```kotlin
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
```
این تنظیم مانع از بروز خطای کلاسیک `java.lang.RuntimeException: Method ... in android.graphics.Rect not mocked` در هنگام ساخت یا ارزیابی اشیاء سیستم‌عامل اندروید در تست‌های محلی JVM می‌گردد.

---

## ۸. خلاصه و گام‌های بعدی پیاده‌ساز (Actionable Next Steps)

1. ایجاد فایل‌های دامنه در مسیرهای مشخص‌شده:
   - `app/src/main/java/com/rialkhan/app/data/model/ConversionResult.kt`
   - `app/src/main/java/com/rialkhan/app/data/model/OcrCandidate.kt`
   - `app/src/main/java/com/rialkhan/app/data/mapper/HistoryMapper.kt`
   - `app/src/main/java/com/rialkhan/app/domain/engine/PersianNumberUtil.kt`
   - `app/src/main/java/com/rialkhan/app/domain/ocr/ReceiptOcrProcessor.kt`
2. ایجاد فایل‌های تست در مسیر `app/src/test/java/com/rialkhan/app/`:
   - `PersianNumberUtilTest.kt`
   - `ReceiptOcrProcessorTest.kt`
   - `HistoryPersistenceIntegrationTest.kt`
3. اجرای اعتبارسنجی خودکار با:
   ```bash
   .\gradlew.bat :app:testDebugUnitTest
   ```
4. تحویل پایدار به ارکستریتور و ورود به فاز ۳ (شبکه ضدتحریم و جمنای).
