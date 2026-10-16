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
import kotlin.math.abs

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

        // A piece of a spaced mobile number: three or four digits, the way "0912 345 6789" is written.
        private val PHONE_PIECE_REGEX = Regex("""\d{3,4}""")
        private const val PHONE_DIGITS = 11

        /**
         * Every digit run that is only a PIECE of a mobile number, collected before any amount is scored.
         *
         * The rule, in two parts, both of which must hold on the SAME line of the receipt:
         *  1. a group that begins with 09 keeps taking the groups that follow it, and the line completes
         *     eleven digits in total;
         *  2. only then is every group of that chain refused as an amount.
         * A run of eleven digits written without separators never reaches this function; the caller
         * refuses it already.
         *
         * WHY the chain must complete: a group that merely starts with 0 is a number, not a phone number,
         * so a line that never completes eleven digits is left completely alone. A receipt total written
         * in groups next to it therefore survives.
         *
         * WHY the chain stops at the end of a line: if it could carry across lines, "0912" on one line plus
         * "450 000" on the next would add up to eleven digits and swallow a real total. Losing a total is
         * worse than keeping a stray number, because a stray number stays in the alternatives list while a
         * lost total is simply gone.
         *
         * Only spaces, tabs and commas cut a line into groups, so an unbroken run such as a compact date
         * is never a group of a phone number and this rule never touches it.
         */
        private fun phonePiecesIn(lines: List<String>): Map<String, Boolean> {
            val phonePieces = HashMap<String, Boolean>()
            for (line in lines) {
                var run = ""
                val groupsOnThisLine = mutableListOf<String>()
                var phoneCompleted = false
                for (piece in line.split(' ', '\t', ',', '\u00A0').mapNotNull { part -> PHONE_PIECE_REGEX.find(part)?.value }) {
                    // Only a group beginning with 09 starts a chain, and a chain never lets a non-09
                    // group in, so a total written next to a phone number cannot be counted into it.
                    run = if (run.isNotEmpty() && run.startsWith("09")) {
                        run + piece
                    } else if (piece.startsWith("09")) {
                        piece
                    } else {
                        ""
                    }
                    if (run.isEmpty()) continue
                    // The key is the group as the receipt wrote it, because that is the exact
                    // string the caller looks up when it refuses an amount.
                    groupsOnThisLine.add(piece)
                    // A finished number closes here, so the next group on this line is its own thing.
                    if (run.length >= PHONE_DIGITS) {
                        phoneCompleted = true
                        run = ""
                    }
                }
                if (phoneCompleted) groupsOnThisLine.forEach { phonePieces[it] = true }
            }
            return phonePieces
        }

        /** Is this digit run, as the input wrote it, only one piece of a mobile number? */
        private fun isPhonePiece(digits: String, phonePieces: Map<String, Boolean>): Boolean =
            phonePieces[digits] == true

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

        // واحدهای پول، دو دستهٔ معنایی و جدا. تفکیک عمداً معنایی است نه الفبایی: «Toman» و «TMN»
        // لاتین‌اند ولی تومان‌اند، و هم‌دسته کردنِ آن‌ها با «غیرتومان» یک مبلغِ لاتین‌برچسبِ تومان را
        // ریال می‌کرد — یعنی همان عدد، ده‌برابر کوچک‌تر، با کاملِ اطمینان.
        val TOMAN_UNIT_TOKENS = listOf("تومان", "Toman", "Tomans", "TMN")
        val RIAL_UNIT_TOKENS = listOf("ریال", "Rial", "Rials", "RLS", "IRR")

        /** همان دو واژه‌ای که [OcrCandidate.currencyUnit] می‌گیرد؛ سومین حالت `null` (نامشخص) است. */
        const val TOMAN_UNIT_FA = "تومان"
        const val RIAL_UNIT_FA = "ریال"

        /**
         * نزدیک‌ترین واژهٔ واحدِ پول به این رقم، و تنها همین را می‌گوید.
         *
         * قاعده، به همین سادگی و بی‌هیچ تقدمِ ساختگی:
         *  ۱) خطی که رقم در آن است (`anchorLineIndex`) از همهٔ خطوط نزدیک‌تر است؛
         *  ۲) در همان خط، واژه‌ای که به رقم نزدیک‌تر است برنده است؛
         *  ۳) دو واژهٔ متفاوت در یک فاصله (مثلاً «ریال» در خط بالا و «تومان» در خط پایین) → `null`؛
         *  ۴) هیچ واژه‌ای نبود → `null`.
         *
         * `null` یعنی واحد نامشخص، و مصرف‌کننده موظف است بپرسد؛ نبودِ شاهد هرگز «ریال» خوانده
         * نمی‌شود. مسیر بینایی ماشین هم همین واژه‌نامه و همین قاعدۀ «نزدیک‌ترین» را از متنِ رسید
         * می‌پرسد ([ReceiptVisionScanner.decideAmountUnit]) تا دو موتور یک‌جا حرف نزنند — این یک
         * تابع خالصِ واژه‌ای است، نه باهوش‌تر کردنِ موتور آفلاین.
         */
        fun nearestUnitIn(amountText: String, lines: List<String>, anchorLineIndex: Int = 0): String? {
            if (lines.isEmpty()) return null
            val anchor = anchorLineIndex.coerceIn(0, lines.lastIndex)
            val hits = mutableListOf<UnitHit>()
            lines.forEachIndexed { index, line ->
                // فاصلۀ خط: خودِ خطِ رقم صفر و هر خطِ دیگر به اندازۀ فاصلۀ خطی‌اش. فاصلۀ نویسه‌ای
                // تنها در خطِ رقم معنا دارد، پس برای همسایه‌ها مقدارِ منفی می‌رود و بی‌اثر می‌ماند.
                val isAnchorLine = index == anchor
                val amountIndex = if (isAnchorLine) amountIndexIn(line, amountText) else -1
                collectUnitHits(line, if (isAnchorLine) 0 else abs(index - anchor), amountIndex, hits)
            }
            if (hits.isEmpty()) return null
            val best = hits.minWithOrNull(
                compareBy<UnitHit> { it.lineDistance }.thenBy { it.charDistance }
            ) ?: return null
            val tied = hits.filter { it.lineDistance == best.lineDistance && it.charDistance == best.charDistance }
                .map { it.unit }
                .distinct()
            return if (tied.size == 1) tied.first() else null
        }

        private fun amountIndexIn(line: String, amountText: String): Int {
            val direct = line.indexOf(amountText)
            if (direct >= 0) return direct
            // رقم‌های رسید ممکن است فارسی باشند و `formattedText` لاتین؛ نرمال‌سازی نویسه‌به‌نویسه است،
            // پس همان خانۀ رقم در رشتهٔ نرمال هم‌جاست. پیدا نشد → منفی، فاصلۀ نویسه‌ای بی‌اثر می‌شود.
            return PersianNumberUtil.toEnglishDigits(line).indexOf(amountText)
        }

        private fun collectUnitHits(line: String, lineDistance: Int, amountIndex: Int, into: MutableList<UnitHit>) {
            if (line.isEmpty()) return
            for (unit in TOMAN_UNIT_TOKENS) collectUnitHitsOf(line, unit, TOMAN_UNIT_FA, lineDistance, amountIndex, into)
            for (unit in RIAL_UNIT_TOKENS) collectUnitHitsOf(line, unit, RIAL_UNIT_FA, lineDistance, amountIndex, into)
        }

        private fun collectUnitHitsOf(
            line: String,
            token: String,
            unit: String,
            lineDistance: Int,
            amountIndex: Int,
            into: MutableList<UnitHit>,
        ) {
            var from = 0
            while (true) {
                val at = line.indexOf(token, from, ignoreCase = true)
                if (at < 0) return
                if (isWholeWord(line, at, token)) {
                    into += UnitHit(lineDistance, if (amountIndex < 0) 0 else abs(at - amountIndex), unit)
                }
                from = at + token.length
            }
        }

        /**
         * واژهٔ لاتین باید واژهٔ کامل باشد: «MATERIAL» با «Rial» هم‌خوانی بی‌ربط می‌گیرد و واحدِ ساختگی
         * به رقم می‌چسباند. واژه‌های فارسی این قید را نمی‌گیرند، چون مرزواژۀ `\b` روی خطِ فارسی در
         * جاوا قابل‌اتکا نیست و «ریال» را هم می‌تواند رد کند.
         */
        private fun isWholeWord(line: String, at: Int, token: String): Boolean {
            if (!token.all { it.code < 128 }) return true
            val before = line.getOrNull(at - 1)
            val after = line.getOrNull(at + token.length)
            return !isLatinAlnum(before) && !isLatinAlnum(after)
        }

        private fun isLatinAlnum(c: Char?): Boolean = c != null && c.code < 128 && c.isLetterOrDigit()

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
     *
     * Rule: a mobile number is refused here in the joined form and, since this loop works token by
     * token, also in its spaced form. Any digit run that is only a piece of one spaced mobile number
     * never becomes a candidate amount.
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

        // Before any scoring: a digit run that is only a piece of a spaced mobile number is never a candidate.
        val phonePieces = phonePiecesIn(sanitizedLines.map { it.sanitizedText })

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
                // جداکنندهٔ این شاخه فاصله را هم می‌پذیرد، پس شماره تلفنِ فاصله‌دار هم به این در می‌خورد
                // و باید همان‌جا رد شود، وگرنه «0912 345 6789» دو عددِ بی‌ربط به کاندیدا می‌دهد.
                val isPhone = cleanDigits.startsWith("09") && cleanDigits.length == 11
                // The joined form is caught above; the spaced form arrives here as separate pieces, so
                // a run that is only a piece of one phone number is refused as well.
                val phonePieceOnly = isPhonePiece(cleanDigits, phonePieces)
                if (amount != null && amount > 0L && !isPhone && !phonePieceOnly) {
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
                // Same rule as the branch above: a piece of a phone number never becomes a figure either.
                val phonePieceOnly = isPhonePiece(candidateStr, phonePieces)
                if (amount != null && amount > 0L && !isPhone && !phonePieceOnly) {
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

        // رتبه‌بندی: اول اطمینان، بعد برچسب «قابل پرداخت»، و در آخر — اگر هر دو برابر بودند —
        // صرفاً بزرگ‌ترین عدد. یعنی در تساوی، کاغذِ رسید چیزی نمی‌گوید و اندازه تصمیم می‌گیرد؛
        // پس رسیدی که مبلغِ کل را کنار رقمی شبیه شمارهٔ کارت یا تاریخ چاپ کرده باشد، ممکن است
        // همان رقمِ نادرست را به عنوان مبلغِ اصلی نشان دهد. این همان رفتارِ فعلی است و عمداً عوض
        // نشده؛ انتخابِ درست در این حالت یک تصمیمِ محصولی است، نه چیزی که این تابع بتواند حدس بزند.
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

        val currentLineText = sanitizedLines[lineIndex].originalLine.rawText
        val prevLineText = sanitizedLines.getOrNull(lineIndex - 1)?.originalLine?.rawText ?: ""
        val nextLineText = sanitizedLines.getOrNull(lineIndex + 1)?.originalLine?.rawText ?: ""

        // پنجرۀ واحد: خطِ رقم در وسط، تا فاصلۀ خطیِ هر واژه درست شمرده شود.
        val neighborhood = listOf(prevLineText, currentLineText, nextLineText)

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

        // ۲. واحدِ پول: نزدیک‌ترین واژه به رقم (+۳۰ امتیاز).
        // پیش از این نخستین واژهٔ فهرست برنده بود و «ریال» اول فهرست بود، پس هر مجاورتی که هر دو
        // واژه را داشت ریال می‌شد؛ و چون «Toman» لاتین «تومان» نداشت، مبلغِ لاتین‌برچسبِ تومان هم
        // ریال خوانده می‌شد. حالا nearestUnitIn نزدیک‌ترین را می‌گیرد و در تساوی چیزی نمی‌گوید —
        // یعنی null، که یعنی نامشخص، نه ریال.
        val detectedUnit = nearestUnitIn(formattedText, neighborhood, anchorLineIndex = 1)
        if (detectedUnit != null) {
            confidence += 30
        }

        // ۳. بررسی بزرگی قلم یا مساحت کادر (+۲۰ امتیاز)
        if (boundingBox != null) {
            val height = boundingBox.bottom - boundingBox.top
            val area = (boundingBox.right - boundingBox.left) * height
            if ((medianHeight > 0 && height > medianHeight) || (medianArea > 0 && area > medianArea)) {
                confidence += 20
            }
        }

        // ۴. فرمت سه‌رقمی استاندارد با جداکننده (+۱۰ امتیاز)
        // جداکنندهٔ این شاخه «,»، «،» و فاصله را هم می‌پذیرد؛ پس «با کاما» نامٔ همهٔ حالت‌ها نیست
        // امتیاز یک نشانٔ واحد است، یعنی از جداکننده چیزی نمی‌گوید و هر سه یک امتیاز می‌گیرد.
        // در نرمال‌سازی «٫» (U+066B) هم حذف می‌شود، ولی الگو آن را هرگز نمی‌پذیرد؛ پس آن حذف بی‌اثر است.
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

    /** یک شاهدِ واحد: فاصلۀ خطی، فاصلۀ نویسه‌ای در خطِ رقم، و خودِ واحد. */
    private data class UnitHit(
        val lineDistance: Int,
        val charDistance: Int,
        val unit: String
    )
}
