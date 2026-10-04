# تحلیل و طرح پیاده‌سازی جامع موتور پردازش OCR آفلاین رسید (Milestone M2 Explorer 2)

این سند حاوی معماری دقیق، کلاس‌های مدل داده، الگوریتم‌های فیلترسازی داده‌های حساس، سیستم امتیازدهی ضریب اطمینان کاندیداها و کدهای کامل سورس `ReceiptOcrProcessor.kt` و تست‌های واحد `ReceiptOcrProcessorTest.kt` منطبق بر بند ۲ سند `TEST_PLAN.md` و نیازمندی‌های `SPEC.md` است.

---

## ۱. معماری و ادغام با Google ML Kit Text Recognition

### ۱.۱. وابستگی و کلاینت ML Kit
کتابخانه رسمی Google ML Kit Text Recognition در فایل `app/build.gradle.kts` به صورت زیر اضافه شده است:
```kotlin
implementation("com.google.mlkit:text-recognition:16.0.1")
```
نمونه‌سازی رسمی کلاینت آفلاین:
```kotlin
val recognizer: TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
```
این کلاینت به صورت ۱۰۰٪ آفلاین و محلی (On-Device) بدون نیاز به اینترنت یا ارسال داده به سرور خارجی عمل می‌کند و با ارقام فارسی، عربی و انگلیسی سازگار است.

### ۱.۲. الگوی ناهمگام Coroutines با ایمنی لغو (Suspend Cancellable Coroutine)
به منظور رعایت استانداردهای Clean Architecture و پرهیز از وابستگی‌های مازاد، پردازش تصویر در پس‌زمینه با `suspendCancellableCoroutine` کپسوله‌سازی می‌شود:
```kotlin
suspend fun processImage(image: InputImage): OcrResult = suspendCancellableCoroutine { continuation ->
    recognizer.process(image)
        .addOnSuccessListener { visionText ->
            val result = processVisionText(visionText)
            continuation.resume(result)
        }
        .addOnFailureListener { exception ->
            continuation.resumeWithException(exception)
        }
        .addOnCanceledListener {
            continuation.cancel()
        }
}
```

### ۱.۳. معماری دولایه (Dual-Layer Architecture) برای تست‌پذیری کامل
به منظور امکان اجرای تست‌های واحد سریع و ایزوله در JVM محلی (`testDebugUnitTest`) بدون نیاز به شبیه‌ساز یا ماک کردن کلاس‌های سنگین ML Kit:
1. **لایه ورودی تصویر (Image Ingestion Layer):** فریم‌های `Bitmap` یا `InputImage` را از طریق ML Kit پردازش کرده و بلوک‌ها و خطوط متنی را به همراه `Rect` استخراج می‌کند.
2. **لایه موتور تحلیل و هیوریستیک (Heuristic Analysis Engine):** متدهای `processVisionText(visionText: Text)` و `processText(rawText: String)` را به یک خط‌لوله مشترک متصل می‌کند. بدین ترتیب تمامی آزمون‌های فیلتر کارت، فیلتر تاریخ، فیلتر شبا، کدهای پیگیری، و امتیازدهی چندکاندیدایی بدون نیاز به اجرای دستگاه اندرویدی در کسری از ثانیه در JUnit اجرا می‌شوند.

---

## ۲. مدل‌های داده (Data Models)

مسیر استقرار: `com.rialkhan.app.data.model`

### ۲.۱. `OcrCandidate`
```kotlin
package com.rialkhan.app.data.model

import android.graphics.Rect

/**
 * کاندیدای استخراج‌شده برای مبلغ تراکنش
 *
 * @property amount مبلغ عددی خالص به ریال (Long 64-bit)
 * @property formattedText متن اصلی یا فرمت‌شده با کاما (مثلاً ۲,۵۰۰,۰۰۰)
 * @property confidence ضریب اطمینان کاندیدا بین ۰ تا ۱۰۰
 * @property boundingBox موقعیت جغرافیایی متن در تصویر (اختیاری)
 * @property label برچسب شناسایی‌شده مجاور (مانند «مبلغ قابل پرداخت»، «خرید»، «تخفیف»)
 * @property currencyUnit واحد پول شناسایی‌شده («ریال» یا «تومان»)
 */
data class OcrCandidate(
    val amount: Long,
    val formattedText: String,
    val confidence: Int,
    val boundingBox: Rect? = null,
    val label: String? = null,
    val currencyUnit: String? = "ریال"
)
```

### ۲.۲. `OcrResult`
```kotlin
package com.rialkhan.app.data.model

/**
 * خروجی جامع پردازش OCR رسید بانکی
 *
 * @property primaryCandidate کاندیدای برتر و منتخب سیستم با بالاترین ضریب اطمینان
 * @property alternatives سایر کاندیداهای معتبر استخراج‌شده، مرتب‌شده به ترتیب نزولی اطمینان
 * @property allCandidates لیست کامل تمامی کاندیداهای شناسایی‌شده
 * @property rawText متن خام پردازش‌شده توسط موتور OCR
 * @property filteredCardNumbers لیست شماره کارت‌های ۱۶ رقمی محافظت‌شده و فیلترشده
 * @property filteredDates لیست تاریخ‌های تراکنش فیلترشده
 * @property filteredIbans لیست شماره‌های شبای فیلترشده
 * @property filteredTrackingCodes لیست کدهای پیگیری، ارجاع و پایانه‌های فیلترشده
 */
data class OcrResult(
    val primaryCandidate: OcrCandidate?,
    val alternatives: List<OcrCandidate> = emptyList(),
    val allCandidates: List<OcrCandidate> = emptyList(),
    val rawText: String = "",
    val filteredCardNumbers: List<String> = emptyList(),
    val filteredDates: List<String> = emptyList(),
    val filteredIbans: List<String> = emptyList(),
    val filteredTrackingCodes: List<String> = emptyList()
) {
    val hasAmount: Boolean get() = primaryCandidate != null
}
```

---

## ۳. فیلترهای داده‌های حساس (Sensitive Data Filters)

به منظور جلوگیری از اشتباه گرفتن شماره کارت، تاریخ، شماره شبا یا کدهای پیگیری با مبالغ تراکنش، الگوریتم فیلترسازی چندمرحله‌ای پیش از استخراج مبالغ اعمال می‌گردد.

### ۳.۱. نرمال‌سازی ارقام فارسی و عربی (Digit Normalization)
تمامی ارقام فارسی (`۰-۹`) و عربی (`٠-٩`) ابتدا به ارقام استاندارد لاتین تبدیل می‌شوند تا رگکس‌ها با دقت ۱۰۰٪ کار کنند:
```kotlin
fun normalizeDigits(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
        when (ch) {
            in '\u06F0'..'\u06F9' -> sb.append((ch.code - 0x06F0 + '0'.code).toChar())
            in '\u0660'..'\u0669' -> sb.append((ch.code - 0x0660 + '0'.code).toChar())
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}
```

### ۳.۲. محافظت از شماره کارت‌های ۱۶ رقمی (Card Number Shielding)
- **الگوی رگکس:** `(?:\b|(?<=\D))(?:\d{4}[-\s]?){4}(?=\D|$)`
- **پوشش:**
  - شماره کارت با خط تیره: `6037-9918-1234-5678`
  - شماره کارت با فاصله: `6037 9918 1234 5678`
  - شماره کارت پیوسته: `6037991812345678`
  - شماره کارت با ارقام فارسی: `۶۰۳۷-۹۹۱۸-۱۲۳۴-۵۶۷۸`
- **رفتار:** شماره کارت به عنوان داده حساس ثبت شده و در متن خط با برچسب `[CARD_SHIELDED]` جایگزین می‌شود تا مانع از استخراج قطعات ۴ رقمی یا عدد ۱۶ رقمی شود.

### ۳.۳. فیلتر کردن تاریخ‌های تراکنش (Date Shielding)
مطابق سناریو ۲.۲ در `TEST_PLAN.md`، تاریخ‌ها چه به صورت اسلش‌دار و چه فشرده ۸ رقمی نباید به عنوان مبلغ تراکنش استخراج شوند:
- **الگوی رگکس اسلش‌دار/خط تیره‌دار:** `(?:\b|(?<=\D))1[34]\d{2}[/-]\d{1,2}[/-]\d{1,2}(?=\D|$)` (مانند `1403/07/12` یا `۱۴۰۳/۰۷/۱۲`)
- **الگوی رگکس تاریخ فشرده ۸ رقمی:** `(?:\b|(?<=\D))1[34]\d{6}(?=\D|$)` (مانند `14030712`)
- **الگوی میلادی:** `(?:\b|(?<=\D))20\d{2}[/-]\d{1,2}[/-]\d{1,2}(?=\D|$)`
- **رفتار:** تطبیق‌ها استخراج شده و در خط با `[DATE_SHIELDED]` جایگزین می‌شوند.

### ۳.۴. فیلتر کردن شماره شبا (IBAN Shielding)
- **الگوی رگکس:** `(?i)(?:\b|(?<=\D))IR\s*(?:\d[-\s]?){24}(?=\D|$)`
- **پوشش:** `IR120120000000001234567890` یا `IR12 0120 0000 0000 1234 5678 90`
- **رفتار:** در لیست `filteredIbans` افزوده شده و با `[IBAN_SHIELDED]` جایگزین می‌شود.

### ۳.۵. فیلتر کردن کدهای پیگیری، ارجاع و شماره پایانه (Tracking & Terminal Filtering)
- **کلیدواژه‌های رگکس:**
  ```kotlin
  val TRACKING_LABEL_REGEX = Regex(
      """(?i)(?:شماره\s*پیگیری|کد\s*پیگیری|پیگیری|شماره\s*ارجاع|کد\s*ارجاع|شماره\s*مرجع|مرجع|RRN|STAN|Trace|Ref|شماره\s*پایانه|پایانه|ترمینال|Terminal|شماره\s*پذیرنده|پذیرنده|Merchant|شماره\s*تراکنش|شماره\s*فاکتور|شماره\s*رسید)[\s:]*([0-9]+)"""
  )
  ```
- **رفتار:** ارقام منتسب به این برچسب‌ها در لیست `filteredTrackingCodes` قرار گرفته و از گردونه کاندیداهای مبلغ حذف می‌شوند.

---

## ۴. موتور امتیازدهی ضریب اطمینان (Confidence Scoring Heuristics)

امتیاز هر کاندیدا در مقیاس ۰ تا ۱۰۰ محاسبه می‌شود:

| عامل امتیازدهی | امتیاز | توضیح |
| :--- | :--- | :--- |
| **مجاورت با کلیدواژه مبلغ** | **+۴۰** | وجود کلماتی چون «مبلغ»، «مبلغ کل»، «خرید»، «مبلغ نهایی» در همان خط یا خطوط مجاور ($\pm 1$) |
| **اولویت کلیدواژه قابل پرداخت** | **+۵ بونوس** | وجود عبارت «قابل پرداخت» یا «مبلغ قابل پرداخت» به عنوان اولویت اول تسویه‌حساب |
| **مجاورت با واحد پول** | **+۳۰** | وجود واژه‌های «ریال»، «تومان»، «Rial»، «RLS»، «Toman» در همان خط یا خطوط مجاور |
| **بزرگی قلم / مساحت کادر (BoundingBox)** | **+۲۰** | مساحت یا ارتفاع BoundingBox کاندیدا بزرگتر از مقدار میانه (Median) کل متون رسید باشد |
| **فرمت سه‌رقمی استاندارد (با کاما)** | **+۱۰** | درج ارقام با جداکننده سه‌رقمی (مانند `۲,۵۰۰,۰۰۰`) که نشان‌دهنده قطعی فرمت پول است |
| **امتیاز پایه مبلغ معتبر** | **+۱۰** | امتیاز اولیه برای هر عدد صحیح در بازه منطقی |

سقف نهایی امتیاز بر روی ۱۰۰ محدود (`coerceIn(0, 100)`) می‌شود.

### الگوریتم رتبه‌بندی و انتخاب کاندیدای برتر:
1. تجمیع کاندیداها با مبالغ یکسان (حفظ بالاترین امتیاز و کامل‌ترین برچسب).
2. مرتب‌سازی بر اساس:
   - ضریب اطمینان (Confidence) به صورت نزولی.
   - در صورت برابری ضریب اطمینان: اولویت به برچسب‌های حاوی «قابل پرداخت».
   - در صورت برابری مجدد: اولویت به مبلغ بزرگتر (مطابق سناریو ۲.۳).
3. `primaryCandidate` به اولین عنصر تخصیص یافته و بقیه در `alternatives` قرار می‌گیرند.

---

## ۵. پیاده‌سازی کامل سورس‌کد `ReceiptOcrProcessor.kt`

مسیر فایل: `c:\Users\edmon\Desktop\rial kahn repo\app\src\main\java\com\rialkhan\app\domain\ocr\ReceiptOcrProcessor.kt`

```kotlin
package com.rialkhan.app.domain.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.data.model.OcrResult
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * موتور آفلاین پردازش OCR رسید بانکی و فاکتور فروشگاهی با Google ML Kit
 */
class ReceiptOcrProcessor(
    private val recognizer: TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
) : AutoCloseable {

    companion object {
        // الگوهای فیلتر داده‌های حساس
        private val CARD_NUMBER_REGEX = Regex("""(?:\b|(?<=\D))(?:\d{4}[-\s]?){4}(?=\D|$)""")
        private val DATE_SLASH_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{2}[/-]\d{1,2}[/-]\d{1,2}(?=\D|$)""")
        private val DATE_COMPACT_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{6}(?=\D|$)""")
        private val DATE_GREGORIAN_REGEX = Regex("""(?:\b|(?<=\D))20\d{2}[/-]\d{1,2}[/-]\d{1,2}(?=\D|$)""")
        private val IBAN_REGEX = Regex("""(?i)(?:\b|(?<=\D))IR\s*(?:\d[-\s]?){24}(?=\D|$)""")
        private val TRACKING_LINE_REGEX = Regex(
            """(?i)(?:شماره\s*پیگیری|کد\s*پیگیری|پیگیری|شماره\s*ارجاع|کد\s*ارجاع|شماره\s*مرجع|مرجع|RRN|STAN|Trace|Ref|شماره\s*پایانه|پایانه|ترمینال|Terminal|شماره\s*پذیرنده|پذیرنده|Merchant|شماره\s*تراکنش|شماره\s*فاکتور|شماره\s*رسید)[\s:]*([0-9]+)"""
        )

        // الگوهای استخراج مبلغ
        private val FORMATTED_AMOUNT_REGEX = Regex("""(?:\b|(?<=\D))\d{1,3}(?:[,،\s]\d{3})+(?=\D|$)""")
        private val RAW_AMOUNT_REGEX = Regex("""(?:\b|(?<=\D))\d{4,15}(?=\D|$)""")

        // کلیدواژه‌های مبلغ
        private val AMOUNT_KEYWORDS = listOf(
            "مبلغ قابل پرداخت",
            "قابل پرداخت",
            "مبلغ نهایی",
            "مبلغ کل",
            "جمع کل",
            "مبلغ تراکنش",
            "مبلغ",
            "خرید",
            "تخفیف",
            "مالیات ارزش افزوده",
            "مالیات",
            "عوارض",
            "بدهی",
            "مانده",
            "Total",
            "Amount",
            "Payment"
        )

        // واحدهای پول
        private val CURRENCY_UNITS = listOf("ریال", "تومان", "Rial", "Rials", "RLS", "Toman", "Tomans", "TMN", "IRR")
    }

    /**
     * پردازش تصویر InputImage از CameraX یا گالری با Coroutine
     */
    suspend fun processImage(image: InputImage): OcrResult = suspendCancellableCoroutine { continuation ->
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val result = processVisionText(visionText)
                continuation.resume(result)
            }
            .addOnFailureListener { exception ->
                continuation.resumeWithException(exception)
            }
            .addOnCanceledListener {
                continuation.cancel()
            }
    }

    /**
     * پردازش تصویر Bitmap با چرخش اختیاری
     */
    suspend fun processBitmap(bitmap: Bitmap, rotationDegrees: Int = 0): OcrResult {
        val inputImage = InputImage.fromBitmap(bitmap, rotationDegrees)
        return processImage(inputImage)
    }

    /**
     * پردازش ساختاریافته خروجی ML Kit Vision Text
     */
    fun processVisionText(visionText: Text): OcrResult {
        val parsedLines = mutableListOf<ParsedLine>()
        var lineIndex = 0

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                parsedLines.add(
                    ParsedLine(
                        rawText = line.text,
                        normalizedText = normalizeDigits(line.text),
                        boundingBox = line.boundingBox,
                        lineIndex = lineIndex++
                    )
                )
            }
        }

        return analyzeLines(parsedLines, visionText.text)
    }

    /**
     * پردازش متن خام متنی (جهت تست‌های واحد و متون کلیپ‌بورد)
     */
    fun processText(rawText: String): OcrResult {
        val lines = rawText.lines()
        val parsedLines = lines.mapIndexed { index, line ->
            ParsedLine(
                rawText = line,
                normalizedText = normalizeDigits(line),
                boundingBox = null,
                lineIndex = index
            )
        }
        return analyzeLines(parsedLines, rawText)
    }

    /**
     * خط‌لوله اصلی فیلترسازی و تحلیل خطوط رسید
     */
    private fun analyzeLines(lines: List<ParsedLine>, fullRawText: String): OcrResult {
        val filteredCards = mutableListOf<String>()
        val filteredDates = mutableListOf<String>()
        val filteredIbans = mutableListOf<String>()
        val filteredTrackingCodes = mutableListOf<String>()

        val sanitizedLines = mutableListOf<SanitizedLine>()

        // فاز ۱: فیلترسازی و محافظت از داده‌های حساس
        for (line in lines) {
            var workingText = line.normalizedText

            // ۱. فیلتر شماره کارت ۱۶ رقمی
            CARD_NUMBER_REGEX.findAll(workingText).forEach { match ->
                filteredCards.add(match.value.trim())
            }
            workingText = CARD_NUMBER_REGEX.replace(workingText, " [CARD_SHIELDED] ")

            // ۲. فیلتر تاریخ‌های تراکنش (اسلش‌دار و ۸ رقمی فشرده)
            DATE_SLASH_REGEX.findAll(workingText).forEach { match ->
                filteredDates.add(match.value.trim())
            }
            workingText = DATE_SLASH_REGEX.replace(workingText, " [DATE_SHIELDED] ")

            DATE_COMPACT_REGEX.findAll(workingText).forEach { match ->
                filteredDates.add(match.value.trim())
            }
            workingText = DATE_COMPACT_REGEX.replace(workingText, " [DATE_SHIELDED] ")

            DATE_GREGORIAN_REGEX.findAll(workingText).forEach { match ->
                filteredDates.add(match.value.trim())
            }
            workingText = DATE_GREGORIAN_REGEX.replace(workingText, " [DATE_SHIELDED] ")

            // ۳. فیلتر شماره شبا
            IBAN_REGEX.findAll(workingText).forEach { match ->
                filteredIbans.add(match.value.trim())
            }
            workingText = IBAN_REGEX.replace(workingText, " [IBAN_SHIELDED] ")

            // ۴. فیلتر کدهای پیگیری، ارجاع و پایانه
            TRACKING_LINE_REGEX.findAll(workingText).forEach { match ->
                val code = match.groupValues.getOrNull(1) ?: match.value
                filteredTrackingCodes.add(code.trim())
            }
            workingText = TRACKING_LINE_REGEX.replace(workingText, " [TRACKING_SHIELDED] ")

            sanitizedLines.add(
                SanitizedLine(
                    originalLine = line,
                    sanitizedText = workingText
                )
            )
        }

        // فاز ۲: محاسبه میانه ارتفاع و مساحت کادرها
        val heights = lines.mapNotNull { it.boundingBox?.let { box -> box.bottom - box.top } }.filter { it > 0 }
        val medianHeight = if (heights.isNotEmpty()) heights.sorted()[heights.size / 2] else 0

        val areas = lines.mapNotNull { it.boundingBox?.let { box -> (box.right - box.left) * (box.bottom - box.top) } }.filter { it > 0 }
        val medianArea = if (areas.isNotEmpty()) areas.sorted()[areas.size / 2] else 0

        // فاز ۳: استخراج و امتیازدهی مبالغ کاندیدا
        val rawCandidates = mutableListOf<OcrCandidate>()

        sanitizedLines.forEachIndexed { index, sanitizedLine ->
            val textToScan = sanitizedLine.sanitizedText

            // استخراج ارقام فرمت‌شده با جداکننده
            FORMATTED_AMOUNT_REGEX.findAll(textToScan).forEach { match ->
                val candidateStr = match.value.trim()
                val cleanDigits = candidateStr.replace(",", "")
                    .replace("،", "")
                    .replace(" ", "")
                    .replace("٫", "")

                val amount = cleanDigits.toLongOrNull()
                if (amount != null && amount > 0L) {
                    val candidate = scoreCandidate(
                        amount = amount,
                        formattedText = candidateStr,
                        lineIndex = index,
                        sanitizedLines = sanitizedLines,
                        boundingBox = sanitizedLine.originalLine.boundingBox,
                        medianHeight = medianHeight,
                        medianArea = medianArea,
                        isFormatted = true
                    )
                    rawCandidates.add(candidate)
                }
            }

            // استخراج ارقام پیوسته (بدون کاما)
            RAW_AMOUNT_REGEX.findAll(textToScan).forEach { match ->
                val candidateStr = match.value.trim()
                val amount = candidateStr.toLongOrNull()
                // نادیده گرفتن اعدادی که قبلاً به صورت فرمت‌شده پیدا شده‌اند یا شماره تلفن هستند
                if (amount != null && amount > 0L && !candidateStr.startsWith("09")) {
                    val alreadyFound = rawCandidates.any { it.amount == amount }
                    if (!alreadyFound) {
                        val candidate = scoreCandidate(
                            amount = amount,
                            formattedText = candidateStr,
                            lineIndex = index,
                            sanitizedLines = sanitizedLines,
                            boundingBox = sanitizedLine.originalLine.boundingBox,
                            medianHeight = medianHeight,
                            medianArea = medianArea,
                            isFormatted = false
                        )
                        rawCandidates.add(candidate)
                    }
                }
            }
        }

        // فاز ۴: حذف تکراری‌ها و رتبه‌بندی کاندیداها
        val deduplicatedCandidates = rawCandidates
            .groupBy { it.amount }
            .map { (_, group) ->
                group.maxWithOrNull(
                    compareBy<OcrCandidate> { it.confidence }
                        .thenBy { if (it.label?.contains("قابل پرداخت") == true) 1 else 0 }
                )!!
            }

        val sortedCandidates = deduplicatedCandidates.sortedWith(
            compareByDescending<OcrCandidate> { it.confidence }
                .thenByDescending { if (it.label?.contains("قابل پرداخت") == true) 1 else 0 }
                .thenByDescending { it.amount }
        )

        val primaryCandidate = sortedCandidates.firstOrNull()
        val alternatives = if (sortedCandidates.size > 1) sortedCandidates.drop(1) else emptyList()

        return OcrResult(
            primaryCandidate = primaryCandidate,
            alternatives = alternatives,
            allCandidates = sortedCandidates,
            rawText = fullRawText,
            filteredCardNumbers = filteredCards.distinct(),
            filteredDates = filteredDates.distinct(),
            filteredIbans = filteredIbans.distinct(),
            filteredTrackingCodes = filteredTrackingCodes.distinct()
        )
    }

    /**
     * محاسبه ضریب اطمینان برای کاندیدای استخراج‌شده
     */
    private fun scoreCandidate(
        amount: Long,
        formattedText: String,
        lineIndex: Int,
        sanitizedLines: List<SanitizedLine>,
        boundingBox: Rect?,
        medianHeight: Int,
        medianArea: Int,
        isFormatted: Boolean
    ): OcrCandidate {
        var confidence = 10 // امتیاز پایه برای مبلغ معتبر
        var detectedLabel: String? = null
        var detectedUnit: String? = "ریال"

        val currentLineText = sanitizedLines[lineIndex].originalLine.rawText
        val prevLineText = sanitizedLines.getOrNull(lineIndex - 1)?.originalLine?.rawText ?: ""
        val nextLineText = sanitizedLines.getOrNull(lineIndex + 1)?.originalLine?.rawText ?: ""

        val neighborhood = listOf(currentLineText, prevLineText, nextLineText)

        // ۱. بررسی مجاورت با کلیدواژه‌های مبلغ (+۴۰ امتیاز)
        for (kw in AMOUNT_KEYWORDS) {
            val foundInSameLine = currentLineText.contains(kw)
            val foundInNeighbor = prevLineText.contains(kw) || nextLineText.contains(kw)

            if (foundInSameLine || foundInNeighbor) {
                confidence += 40
                detectedLabel = kw

                // بونوس اختصاصی برای «قابل پرداخت» (+۵ امتیاز)
                if (kw.contains("قابل پرداخت")) {
                    confidence += 5
                }
                break
            }
        }

        // ۲. بررسی مجاورت با واحدهای پول (+۳۰ امتیاز)
        for (unit in CURRENCY_UNITS) {
            val foundUnit = neighborhood.any { it.contains(unit, ignoreCase = true) }
            if (foundUnit) {
                confidence += 30
                detectedUnit = if (unit.contains("تومان", ignoreCase = true)) "تومان" else "ریال"
                break
            }
        }

        // ۳. بررسی بزرگی قلم یا مساحت کادر (+۲۰ امتیاز)
        if (boundingBox != null) {
            val height = boundingBox.bottom - boundingBox.top
            val area = (boundingBox.right - boundingBox.left) * height
            if ((medianHeight > 0 && height > medianHeight) || (medianArea > 0 && area > medianArea)) {
                confidence += 20
            }
        }

        // ۴. فرمت سه‌رقمی استاندارد با کاما (+۱۰ امتیاز)
        if (isFormatted) {
            confidence += 10
        }

        return OcrCandidate(
            amount = amount,
            formattedText = formattedText,
            confidence = confidence.coerceIn(0, 100),
            boundingBox = boundingBox,
            label = detectedLabel,
            currencyUnit = detectedUnit
        )
    }

    /**
     * نرمال‌سازی ارقام فارسی و عربی به ارقام استاندارد لاتین
     */
    private fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u06F0'..'\u06F9' -> sb.append((ch.code - 0x06F0 + '0'.code).toChar())
                in '\u0660'..'\u0669' -> sb.append((ch.code - 0x0660 + '0'.code).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    override fun close() {
        recognizer.close()
    }

    internal data class ParsedLine(
        val rawText: String,
        val normalizedText: String,
        val boundingBox: Rect?,
        val lineIndex: Int
    )

    private data class SanitizedLine(
        val originalLine: ParsedLine,
        val sanitizedText: String
    )
}
```

---

## ۶. پیاده‌سازی کامل تست‌های واحد `ReceiptOcrProcessorTest.kt`

مسیر فایل: `c:\Users\edmon\Desktop\rial kahn repo\app\src\test\java\com\rialkhan\app\ReceiptOcrProcessorTest.kt`

تمامی سناریوهای آزمون زیر به صورت دقیق سناریوهای بخش ۲ سند `TEST_PLAN.md` و تمام حالات لبه‌ای را پوشش می‌دهند:

```kotlin
package com.rialkhan.app

import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * تست‌های واحد جامع موتور پردازش OCR رسید بانکی (مطابق با TEST_PLAN.md §2)
 */
class ReceiptOcrProcessorTest {

    private lateinit var processor: ReceiptOcrProcessor

    @Before
    fun setUp() {
        processor = ReceiptOcrProcessor()
    }

    /**
     * سناریو ۲.۱: جلوگیری از تداخل با شماره کارت بانکی ۱۶ رقمی (Card Number Shielding)
     * ورودی: تصویری شامل عدد ۱۶ رقمی 6037-9918-1234-5678 و عدد مبلغ 2,500,000 ریال.
     * رفتار صحیح: فیلتر شدن عدد ۱۶ رقمی و استخراج ۲,۵۰۰,۰۰۰ ریال به عنوان کاندیدای اصلی.
     */
    @Test
    fun testScenario2_1_cardNumberShielding() {
        val receiptText = """
            شرکت به‌پرداخت ملت
            رسید پذیرنده
            شماره کارت: 6037-9918-1234-5678
            مبلغ: 2,500,000 ریال
            وضعیت: تراکنش موفق
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertTrue("باید حداقل یک کاندیدای معتبر استخراج شده باشد", result.hasAmount)
        assertNotNull("کاندیدای اصلی نباید نال باشد", result.primaryCandidate)
        assertEquals("مبلغ استخراج‌شده باید دقیقاً ۲,۵۰۰,۰۰۰ ریال باشد", 2500000L, result.primaryCandidate!!.amount)
        assertEquals("شماره کارت باید در لیست فیلترشده‌ها قرار گرفته باشد", 1, result.filteredCardNumbers.size)
        assertTrue("شماره کارت فیلترشده باید مطابق ورودی باشد", result.filteredCardNumbers.first().contains("6037"))
        assertTrue("ضریب اطمینان باید حداقل ۸۰ باشد", result.primaryCandidate!!.confidence >= 80)
    }

    /**
     * سناریو ۲.۱ تکمیل‌شده: شماره کارت پیوسته بدون خط‌تیره و ارقام فارسی
     */
    @Test
    fun testScenario2_1_persianDigitsCardShielding() {
        val receiptText = """
            بانک پاسارگاد
            کارت: ۶۰۳۷۹۹۱۸۱۲۳۴۵۶۷۸
            مبلغ: ۲,۵۰۰,۰۰۰ ریال
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertNotNull(result.primaryCandidate)
        assertEquals(2500000L, result.primaryCandidate!!.amount)
        assertEquals(1, result.filteredCardNumbers.size)
    }

    /**
     * سناریو ۲.۲: جلوگیری از اشتباه گرفتن تاریخ با مبلغ (Date Shielding)
     * ورودی: تاریخ تراکنش به صورت 1403/07/12 یا 14030712.
     * رفتار صحیح: الگوی تاریخ نباید به عنوان مبلغ تراکنش استخراج شود.
     */
    @Test
    fun testScenario2_2_dateShielding_slashedDate() {
        val receiptText = """
            پایانه فروشگاهی سداد
            تاریخ: 1403/07/12
            زمان: 14:30:25
            مبلغ: 750,000 ریال
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertNotNull(result.primaryCandidate)
        assertEquals(750000L, result.primaryCandidate!!.amount)
        assertEquals(1, result.filteredDates.size)
        assertTrue("تاریخ ۱۴۰۳/۰۷/۱۲ باید فیلتر شده باشد", result.filteredDates.first().contains("1403"))
        assertFalse("تاریخ نباید در لیست مبالغ کاندیدا باشد", result.allCandidates.any { it.amount == 14030712L })
    }

    /**
     * سناریو ۲.۲ تکمیل‌شده: تاریخ فشرده ۸ رقمی بدون اسلش (14030712)
     */
    @Test
    fun testScenario2_2_dateShielding_compactEightDigits() {
        val receiptText = """
            رسید تراکنش
            تاریخ تراکنش: 14030712
            مبلغ کل: 1,800,000 ریال
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertNotNull(result.primaryCandidate)
        assertEquals(1800000L, result.primaryCandidate!!.amount)
        assertEquals(1, result.filteredDates.size)
        assertFalse("تاریخ ۸ رقمی نباید به عنوان مبلغ استخراج شود", result.allCandidates.any { it.amount == 14030712L })
    }

    /**
     * سناریو ۲.۳: رسیدهای چندمبلغی با تخفیف، مالیات و مبلغ قابل پرداخت (Multi-Candidate Ranking)
     * ورودی: فاکتور خرید شامل «مبلغ خرید»، «تخفیف»، «مالیات ارزش افزوده» و «مبلغ نهایی قابل پرداخت».
     * رفتار صحیح: استخراج تمام مبالغ، قرارگیری مبلغ «قابل پرداخت» در صدر کاندیداها.
     */
    @Test
    fun testScenario2_3_multiCandidateInvoiceRanking() {
        val invoiceText = """
            فروشگاه زنجیره‌ای افق کوروش
            مبلغ خرید: 15,000,000 ریال
            تخفیف: 2,000,000 ریال
            مالیات ارزش افزوده: 1,170,000 ریال
            مبلغ نهایی قابل پرداخت: 14,170,000 ریال
            از خرید شما سپاسگزاریم
        """.trimIndent()

        val result = processor.processText(invoiceText)

        assertNotNull(result.primaryCandidate)
        // کاندیدای اصلی باید مبلغ دارای برچسب قابل پرداخت باشد
        assertEquals("کاندیدای برتر باید مبلغ قابل پرداخت باشد", 14170000L, result.primaryCandidate!!.amount)
        assertTrue("برچسب باید حاوی قابل پرداخت باشد", result.primaryCandidate!!.label?.contains("قابل پرداخت") == true)

        // سایر مبالغ باید در alternatives موجود باشند
        assertEquals("باید ۳ کاندیدای جایگزین وجود داشته باشد", 3, result.alternatives.size)
        val alternativeAmounts = result.alternatives.map { it.amount }
        assertTrue(alternativeAmounts.contains(15000000L))
        assertTrue(alternativeAmounts.contains(2000000L))
        assertTrue(alternativeAmounts.contains(1170000L))
    }

    /**
     * سناریو فیلتر شماره شبا (IBAN Shielding)
     */
    @Test
    fun testIbanShielding() {
        val receiptText = """
            انتقال وجه پایا
            شبا مقصد: IR120120000000001234567890
            مبلغ: 85,000,000 ریال
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertNotNull(result.primaryCandidate)
        assertEquals(85000000L, result.primaryCandidate!!.amount)
        assertEquals(1, result.filteredIbans.size)
        assertTrue(result.filteredIbans.first().startsWith("IR", ignoreCase = true))
    }

    /**
     * سناریو فیلتر کدهای پیگیری، ارجاع و پایانه‌های فروشگاهی
     */
    @Test
    fun testTrackingAndTerminalShielding() {
        val receiptText = """
            پذیرنده: فروشگاه مرکزی
            شماره پایانه: 12345678
            کد پیگیری: 98765432
            شماره ارجاع: 000012345678
            مبلغ: 3,450,000 ریال
        """.trimIndent()

        val result = processor.processText(receiptText)

        assertNotNull(result.primaryCandidate)
        assertEquals(3450000L, result.primaryCandidate!!.amount)
        assertTrue("کدهای پیگیری و پایانه باید ثبت شده باشند", result.filteredTrackingCodes.isNotEmpty())
        assertFalse("شماره پایانه نباید به عنوان مبلغ تلقی شود", result.allCandidates.any { it.amount == 12345678L })
    }

    /**
     * سناریو رسید بدون مبلغ / متون نویز
     */
    @Test
    fun testNoiseReceipt_noAmountFound() {
        val noiseText = """
            سوپرمارکت نمونه
            ساعت کاری: ۸ صبح الی ۲۳
            شعبه خیابان ولیعصر
        """.trimIndent()

        val result = processor.processText(noiseText)

        assertFalse(result.hasAmount)
        assertNull(result.primaryCandidate)
        assertTrue(result.allCandidates.isEmpty())
    }
}
```

---

## ۷. یکپارچه‌سازی با لایه پایگاه‌داده Room و UI Compose

### ۷.۱. تبدیل کاندیدای OCR به موجودیت سوابق (`HistoryItemEntity`)
هنگامی که کاربر در صفحه `ScanScreen` کاندیدای استخراج‌شده را تأیید می‌کند، یا مبلغ را به سوابق اضافه می‌کند:
```kotlin
fun createHistoryEntityFromOcr(
    candidate: OcrCandidate,
    receiptType: String = HistoryItemEntity.RECEIPT_TYPE_RECEIPT
): HistoryItemEntity {
    val rial = candidate.amount
    val conversion = PersianNumberUtil.convertRialToToman(rial)

    return HistoryItemEntity(
        rawAmount = candidate.formattedText,
        rialAmount = rial,
        tomanAmount = conversion.tomanAmount,
        tomanWords = conversion.tomanWords,
        timestamp = System.currentTimeMillis(),
        type = HistoryItemEntity.TYPE_SCAN,
        receiptType = receiptType,
        notes = candidate.label ?: "اسکن خودکار رسید"
    )
}
```

### ۷.۲. نمایش در UI کامپوز (`ScanScreen`)
- هایلایت کاندیدای اصلی با گرادیان شیشه‌ای تم جاری (بنفش/سبز مطابق دیزاین سیستم).
- نمایش کارت‌های کوچک برای `alternatives` در پایین کادر دوربین به صورت چیپ‌های قابل کلیک (`FilterChip` یا `GlassCard`) جهت تغییر سریع مبلغ انتخابی بدون نیاز به اسکن مجدد.
