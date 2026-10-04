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
import com.rialkhan.app.domain.engine.PersianNumberUtil
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * موتور آفلاین پردازش OCR رسید بانکی و فاکتور فروشگاهی با Google ML Kit
 */
class ReceiptOcrProcessor(
    recognizer: TextRecognizer? = null
) : AutoCloseable {

    private var activeRecognizer: TextRecognizer? = recognizer

    private fun getRecognizer(): TextRecognizer {
        if (activeRecognizer == null) {
            activeRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        return activeRecognizer!!
    }

    companion object {
        // الگوهای فیلتر داده‌های حساس
        val CARD_NUMBER_REGEX = Regex("""(?:\b|(?<=\D))(?:\d{4}[-\s]?){3}\d{4}(?=\D|$)""")
        val DATE_SLASH_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{2}[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])(?=\D|$)""")
        val DATE_COMPACT_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])(?=\D|$)""")
        val DATE_GREGORIAN_REGEX = Regex("""(?:\b|(?<=\D))20\d{2}[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])(?=\D|$)""")
        val IBAN_REGEX = Regex("""(?i)(?:\b|(?<=\D))IR\s*(?:\d[-\s]?){24}(?=\D|$)""")
        val TRACKING_LINE_REGEX = Regex(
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
            "مبلغ خرید",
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
            return DATE_SLASH_REGEX.containsMatchIn(normalized) ||
                    DATE_COMPACT_REGEX.matches(normalized) ||
                    DATE_GREGORIAN_REGEX.containsMatchIn(normalized)
        }

        /**
         * بررسی تطابق با شماره شبا
         */
        fun isIban(text: String): Boolean {
            val normalized = PersianNumberUtil.toEnglishDigits(text).replace(" ", "").uppercase()
            return normalized.startsWith("IR") && normalized.length == 26 && normalized.substring(2).all { it.isDigit() }
        }

        /**
         * استخراج کاندیداها به عنوان متد استاتیک برای سهولت تست
         */
        fun extractCandidatesFromText(rawText: String): List<OcrCandidate> {
            val processor = ReceiptOcrProcessor()
            return processor.processText(rawText).allCandidates
        }
    }

    /**
     * پردازش تصویر InputImage از CameraX یا گالری با Coroutine
     */
    suspend fun processImage(image: InputImage): OcrResult = suspendCancellableCoroutine { continuation ->
        getRecognizer().process(image)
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
                        normalizedText = PersianNumberUtil.toEnglishDigits(line.text),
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
                normalizedText = PersianNumberUtil.toEnglishDigits(line),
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

            // ۲. فیلتر تاریخ‌های تراکنش (اسلش‌دار، خط‌تیره‌دار و ۸ رقمی فشرده)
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
                // نادیده گرفتن شماره تلفن‌های همراه (09xxxxxxxxx)
                val isPhone = candidateStr.startsWith("09") && candidateStr.length == 11
                if (amount != null && amount > 0L && !isPhone) {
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

        // ۱. بررسی مجاورت با کلیدواژه‌های مبلغ (اولویت اول: همان خط، اولویت دوم: همسایه)
        var kwFound = false
        for (kw in AMOUNT_KEYWORDS) {
            if (currentLineText.contains(kw)) {
                confidence += 40
                detectedLabel = kw
                if (kw.contains("قابل پرداخت")) {
                    confidence += 15
                }
                kwFound = true
                break
            }
        }
        if (!kwFound) {
            for (kw in AMOUNT_KEYWORDS) {
                if (prevLineText.contains(kw) || nextLineText.contains(kw)) {
                    confidence += 25
                    detectedLabel = kw
                    if (kw.contains("قابل پرداخت")) {
                        confidence += 5
                    }
                    break
                }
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

    override fun close() {
        activeRecognizer?.close()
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
