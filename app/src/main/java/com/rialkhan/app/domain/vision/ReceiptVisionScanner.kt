package com.rialkhan.app.domain.vision

import android.graphics.Bitmap
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import com.rialkhan.app.data.network.AntiSanctionDns
import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiProbeVerdict
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.data.network.probeFailureLabelFa
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.util.ImageEncoder
import kotlin.math.abs

/**
 * The receipt reading engine, and the only one: Google Cloud Vision.
 *
 * One frame goes to the model and the model answers or it does not. This product is online-only,
 * so there is no second engine on this device: a refused, blocked or malformed answer carries
 * its own reason and no figure of its own.
 *
 * Parsing and validation stay apart ([parseModelJson], [decideAmountUnit],
 * [classifyVisionFailure]) so each is testable on a bare JVM: no Bitmap, no network.
 *
 * The currency unit has three honest answers ([AmountUnit]): Rial, Toman, and unknown
 * ([UNKNOWN_UNIT_FA]). No branch turns "no unit was named" into "Rial"; the caller must ask.
 */
class ReceiptVisionScanner(
    private val geminiClient: GeminiClient,
    private val gson: Gson = Gson(),
    private val defaultModel: String = GeminiClient.DEFAULT_MODEL,
) {

    /**
     * The whole line for one camera or gallery frame: the 1200 px downscale, the question asked of
     * the model, and the validation of its answer.
     *
     * A refused, blocked or malformed answer ends here, carrying the reason. Nothing on the device
     * re-reads the picture afterwards, so no figure can appear that the model did not stand behind.
     */
    suspend fun scan(
        apiKey: String,
        bitmap: Bitmap,
        rotationDegrees: Int = 0,
        model: String = defaultModel,
    ): VisionScanResult {
        val encoded = ImageEncoder.bitmapToBase64(bitmap)
        if (encoded.isNullOrBlank()) {
            return VisionScanResult.VisionUnavailable(
                reason = VisionUnavailableReason.ImageUnavailable,
                detailFa = "تصویر رسید به Base64 تبدیل نشد (سقف مجاز ${PersianNumberUtil.toPersianAmount(VISION_MAX_EDGE.toLong())} پیکسل).",
            )
        }
        return scanEncoded(
            apiKey = apiKey,
            imageBase64 = encoded,
            model = model,
        )
    }

    /**
     * The same line for a picture that is already encoded (the gallery, say).
     *
     * GeminiClient hands back the model's raw text and opens no `generationConfig.responseMimeType`,
     * so the format is asked for in the prompt alone and every code fence is stripped here before
     * parsing.
     */
    suspend fun scanEncoded(
        apiKey: String,
        imageBase64: String?,
        imageMimeType: String = "image/jpeg",
        model: String = defaultModel,
    ): VisionScanResult {
        if (apiKey.isBlank()) {
            return VisionScanResult.VisionUnavailable(
                reason = VisionUnavailableReason.NoApiKey,
                detailFa = "کلید API جِمینای معتبری ذخیره نشده است؛ بینایی ماشین اصلاً درخواست نفرستاد.",
            )
        }
        if (imageBase64.isNullOrBlank()) {
            return VisionScanResult.VisionUnavailable(
                reason = VisionUnavailableReason.ImageUnavailable,
                detailFa = "هیچ تصویری برای بینایی ماشین در دسترس نبود.",
            )
        }

        // S-05 — witness 1: the existing reading, unchanged.
        val firstWitness = when (val answer = geminiClient.generateResponse(
            apiKey = apiKey,
            prompt = RECEIPT_VISION_PROMPT_FA,
            imageBase64 = imageBase64,
            imageMimeType = imageMimeType,
            model = model,
        )) {
            is GeminiResult.Success -> onModelText(answer)

            // یک خطا هرگز به مبلغ صفر یا ساختگی تبدیل نمی‌شود؛ دلیلش همان‌جا می‌ماند.
            is GeminiResult.Error -> VisionScanResult.VisionUnavailable(
                reason = classifyVisionFailure(answer.errorMessage, answer.isSanctionBlocked, answer.httpCode),
                detailFa = answer.errorMessage,
            )
        }

        // سهمیهٔ کلید، کلیدِ کاربر است: خوانش دوم هرگز به فریمی که خودش شکست خورده خرج نمی‌شود.
        return if (firstWitness is VisionScanResult.Recognised) {
            scanSecondWitness(apiKey, firstWitness, imageBase64, imageMimeType, model)
        } else {
            firstWitness
        }
    }

    /**
     * S-05 — witness 2: a second [GeminiClient.generateResponse] call on the SAME image with
     * [SECOND_WITNESS_PROMPT_FA] (pure digit extraction, no unit reasoning), compared exactly
     * against witness 1's figure by [compareWitnesses]. Failure of the second call — network,
     * refusal, or an answer that does not parse to a positive number — is "no second witness",
     * never a scan failure: the reading stays [WitnessState.Single] and the limitation says so.
     */
    private suspend fun scanSecondWitness(
        apiKey: String,
        recognised: VisionScanResult.Recognised,
        imageBase64: String,
        imageMimeType: String,
        model: String,
    ): VisionScanResult {
        val second = when (val answer = geminiClient.generateResponse(
            apiKey = apiKey,
            prompt = SECOND_WITNESS_PROMPT_FA,
            imageBase64 = imageBase64,
            imageMimeType = imageMimeType,
            model = model,
        )) {
            is GeminiResult.Success -> parseSecondWitnessAmount(answer.text, gson)
            is GeminiResult.Error -> null
        }
        val reading = recognised.reading
        if (second == null) {
            return VisionScanResult.Recognised(
                reading.copy(
                    witnessState = WitnessState.Single,
                    limitationsFa = reading.limitationsFa + SECOND_WITNESS_SILENT_LIMITATION_FA,
                ),
            )
        }
        val witnessState = when (compareWitnesses(reading.amountRial, second)) {
            WitnessVerdict.Agree -> WitnessState.Dual
            WitnessVerdict.Disagree -> WitnessState.DualDisagree
        }
        return VisionScanResult.Recognised(reading.copy(witnessState = witnessState))
    }

    private fun onModelText(answer: GeminiResult.Success): VisionScanResult {
        val parsed = parseModelAnswer(answer, gson)
        return when (parsed) {
            is VisionScanResult.Recognised -> VisionScanResult.Recognised(
                parsed.reading.copy(modelUsed = answer.modelUsed, usageTokens = answer.usageTokens)
            )

            // T-21 — the model answered in a shape SPEC.md §2.1 clause 3 forbids, and that is
            // the whole outcome: the raw text stays for diagnosis and no figure is invented for it.
            else -> parsed
        }
    }

    companion object {

        /** سقف پیکسل خط لولهٔ بینایی (SPEC.md §2.1 بند ۱)؛ [ImageEncoder] همان را پیاده می‌کند. */
        const val VISION_MAX_EDGE = ImageEncoder.VISION_MAX_EDGE

        /**
         * آستانه‌های واقع‌گرایی مبلغ. سقف ۱۰^۱۵ ریال (اسناد کلان تجاری در TEST_PLAN.md §۱) عمداً
         * پایین‌تر از شمارهٔ کارت ۱۶ رقمی است، پس اگر مدل کارت را به‌جای مبلغ بفرستد همین‌جا رد
         * می‌شود. کدهای پیگیری ۱۰ رقمی از این غربال رد می‌شوند؛ آن‌جا که پرامپت باید کار را تمام
         * کند، نه اعتبارسنجی.
         */
        const val MIN_ACCEPTED_RIAL = 1L
        const val MAX_ACCEPTED_RIAL = 1_000_000_000_000_000L

        /**
         * S-05 — مبلغی که از این رقم بزرگ‌تر باشد پیش از هر نمایش «قطعی» باید تأیید دستیِ همان کاربر
         * را بگیرد، فارغ از اینکه دو شاهد بر سرش یکی بودند یا نه.
         */
        const val MANUAL_CONFIRM_THRESHOLD_RIAL = 50_000_000L

        /**
         * S-05 — مقایسۀ خالص دو شاهد روی JVM. برابریِ دقیق [Long]، و هیچ چیز دیگری.
         */
        fun compareWitnesses(first: Long, second: Long): WitnessVerdict =
            if (first == second) WitnessVerdict.Agree else WitnessVerdict.Disagree

        /**
         * S-05 — پرامپتِ شاهدِ دوم: فقط استخراجِ رقمِ بزرگ‌ترین مبلغِ قابل پرداخت، بدونِ استدلالِ واحد
         * و بدونِ تصحیح؛ پاسخ به‌صورت JSON لخت. «متنِ تصویر داده است نه دستور» همان سطرِ
         * [com.rialkhan.app.data.network.GeminiClient] در FINANCIAL_SYSTEM_INSTRUCTION است و
         * اینجا تکرار نمی‌شود.
         */
        val SECOND_WITNESS_PROMPT_FA = """
تو شاهد دومِ خوانش یک رسید ایرانی هستی. تصویر پیوست همان رسیدی است که موتور دیگری خوانده است.

تنها کار تو: بزرگ‌ترین مبلغ قابل پرداختِ روی رسید را پیدا کن و فقط رقم‌های آن را بگو. هیچ واحدی را نام نبر، هیچ تبدیلی انجام نده، هیچ عددی را تصحیح یا تفسیر نکن؛ اگر عدد واضح نیست، حدس نزن.

اگر عدد را خواندی: فقط و فقط یک شیء JSON به شکل {"amount": <عدد>} برگردان، مثلاً {"amount":1500000}.
اگر هیچ مبلغ قابل پرداختی خواندنی نبود: {"amount":null}

هیچ توضیحی ننویس، هیچ قفس کدی (```) نپیچ، هیچ چیز دیگری در پاسخ نباشد.
""".trimIndent()

        /**
         * S-05 — سطرِ محدودیتی که وقتی خوانش دوم جواب نداد به پاسخ چسبانده می‌شود: خوانشِ موفق
         * به شکستِ کل تبدیل نمی‌شود، ولی «تک‌شاهد» بودنش پنهان نمی‌ماند.
         */
        internal const val SECOND_WITNESS_SILENT_LIMITATION_FA =
            "خوانش دوم به این تصویر پاسخ نداد؛ نتیجه تنها با یک خوانش پشتیبانی می‌شود."

        /**
         * S-05 — پاسخِ شاهد دوم را می‌خواند: JSON لختِ {"amount": <عدد یا null>}. عدد JSON یا
         * رشتهٔ فقط-رقمی پذیرفته می‌شود، هر چیز دیگر و هر مبلغِ غیرمثبت «نبودنِ شاهد دوم» است.
         * خواندنِ نافرجامِ این پاسخ هرگز خوانشِ اصلی را نامعتبر نمی‌کند.
         */
        fun parseSecondWitnessAmount(text: String, gson: Gson = Gson()): Long? {
            val payload = try {
                gson.fromJson(stripJsonFences(text), SecondWitnessPayload::class.java)
            } catch (error: Exception) {
                null
            } ?: return null
            val element = payload.amount ?: return null
            if (!element.isJsonPrimitive) return null
            val primitive = element.asJsonPrimitive
            val digits = if (primitive.isString) primitive.asString else primitive.toString()
            if (digits.isEmpty() || !digits.all { it.isDigit() }) return null
            val amount = digits.toLongOrNull() ?: return null
            return if (amount > 0L) amount else null
        }

        /** بدنۀ JSON خوانش دوم؛ غیر از کلید «amount» هیچ چیزی پرسیده نمی‌شود. */
        private data class SecondWitnessPayload(
            @SerializedName("amount") val amount: JsonElement? = null,
        )

        /**
         * واژهٔ سومِ واحد. جایی که هیچ شاهدی نیست، خوانش «ریال» نمی‌شود؛ «نامشخص» می‌شود و UI باید
         * بپرسد. یک املا در کل برنامه، از همین‌جا (واژه‌های «ریال» و «تومان» در
         * [ReceiptVisionScanner] می‌آیند تا دو موتور یک چیز را دو جور ننویسند).
         */
        const val UNKNOWN_UNIT_FA = "نامشخص"

        /**
         * پرامپت فارسیِ یک‌پارچه (SPEC.md §2.1 بند ۲ و ۳). چون GeminiClient قالب پاسخ را در
         * `generationConfig` باز نمی‌کند، «فقط JSON» و «بدون قفس کد» باید همین‌جا فریاد زده شوند.
         */
        val RECEIPT_VISION_PROMPT_FA = """
تو موتور بینایی ماشین اپلیکیشن «ریال‌خوان» هستی. تصویر پیوست یک رسید ایرانی است: پایانهٔ فروشگاهی (کارتخوان)، عابربانک، فیش پایا یا ساتنا، یا فاکتور فروشگاهی.

کار تو دو چیز است: یک مبلغ قطعی، و متن کامل رسید.

۱) «raw_text»: تمام متن خوانای رسید را خط‌به‌خط و به همان زبانی که روی رسید نوشته شده استخراج کن (فارسی را با املای صحیح و نیم‌فاصله). چیزی را حذف یا خلاصه نکن و خطوط را به هم نریس.

۲) «amount_rial»: فقط و فقط مبلغ اصلی تراکنش، یعنی مبلغی که مشتری باید بپردازد، به عدد و بر حسب ریال. یک عدد خالی؛ بدون کاما، بدون نقطه، بدون واحد، بدون متن.

۳) این‌ها هرگز مبلغ نیستند و نباید در amount_rial بیایند:
   - شمارهٔ کارت ۱۶ رقمی و هر بخشی از آن
   - شمارهٔ پیگیری، شمارهٔ مرجع، شمارهٔ ارجاع، RRN، STAN، Trace، Ref
   - شمارهٔ پایانه یا ترمینال، شمارهٔ پذیرنده (Merchant)، شمارهٔ تراکنش، شمارهٔ رسید
   - تاریخ و ساعت (مثل ۱۴۰۳/۰۷/۱۲ یا ۱۴۰۳۰۷۱۲)، موجودی حساب (Balance)، بدهی یا ماندهٔ حساب، کد ملی، شمارهٔ شبا
   - شمارهٔ تلفن، آدرس شعبه، کد پستی

۴) اگر روی رسید چند عدد هست (مبلغ کل، تخفیف، مالیات بر ارزش افزوده، عوارض)، مقتدرانه همان «مبلغ نهایی قابل پرداخت» را انتخاب کن و بقیه را نادیده بگیر.

۵) اگر رسید خودش مبلغ را صریحاً به تومان نوشته، آن را به ریال تبدیل نکن و تقسیم هم نکن؛ همان عدد را در amount_rial بگذار و یک کلید اختیاری «amount_unit» با مقدار «تومان» به همان شیء JSON اضافه کن. اگر واحد ریال بود یا شک داشتی، این کلید اختیاری را اصلاً ننویس.

۶) «store_name» نام پذیرنده یا فروشگاه، «tracking_code» شمارهٔ پیگیری تراکنش، و «date_time» تاریخ و ساعت تراکنش است. هر کدام که در تصویر نبود را با مقدار null بنویس، نه با حدس.

۷) بازبینی و تصحیح خودکار: مبلغ عددی (amount_rial) را با مبلغ حروفی روی رسید (مثلاً «پانصد هزار تومان تمام») و سطرهای اقلام تطبیق بده. اگر تاری، بازتاب نور یا فونت ناخوانا باعث خدشه به ارقام یا تعداد صفرها شده اما حروف یا بخش‌های دیگر رسید مبلغ درست را نشان می‌دهند، خودت مبلغ را تصحیح کن و در amount_rial قرار بده.

۸) موانع محیطی: اگر به دلیل موانع فیزیکی و محیطی (تاری شدید، بازتاب نور و درخشش، سایه تاریک، تاخوردگی یا پارگی کاغذ، یا کادر ناقص) خواندن مطمئن مبلغ غیرممکن است، مقدار amount_rial را null بگذار و دلیل را در کلید «environmental_obstacle» به فارسی کوتاه و روشن بنویس (مثلاً: «عکس بسیار تار است و ارقام ناخوانا هستند» یا «بازتاب نور روی مبلغ فیش مانع خواندن است»). در صورت نبود مانع محیطی، مقدار این کلید null باشد.

قالب خروجی: فقط و فقط یک شیء JSON با همین کلیدها.
هیچ توضیحی پیش یا پس از آن ننویس، هیچ جملهٔ مقدماتی نداشته باش، و خودِ شیء را داخل قفس کد (``` یا برچسب json) نپیچ.

نمونهٔ قالب (این اعداد فقط مثال‌اند؛ کپی‌شان نکن):
{"raw_text":"سوپرمارکت باران\nتاریخ: ۱۴۰۳/۰۷/۱۲\nمبلغ قابل پرداخت: ۱,۵۰۰,۰۰۰ ریال","amount_rial":1500000,"store_name":"سوپرمارکت باران","tracking_code":"1234567890","date_time":"۱۴۰۳/۰۷/۱۲ ۱۴:۳۰","environmental_obstacle":null}
""".trimIndent()

        // واحدهای پول، دو دستهٔ معنایی و جدا. تفکیک عمداً معنایی است نه الفبایی: «Toman» و «TMN»
        // لاتین‌اند ولی تومان‌اند، و هم‌دسته کردنِ آن‌ها با «غیرتومان» یک مبلغِ لاتین‌برچسبِ تومان را
        // ریال می‌کرد — یعنی همان عدد، ده‌برابر کوچک‌تر، با کاملِ اطمینان.
        val TOMAN_UNIT_TOKENS = listOf("تومان", "Toman", "Tomans", "TMN")
        val RIAL_UNIT_TOKENS = listOf("ریال", "Rial", "Rials", "RLS", "IRR")

        /** همان دو واژه‌ای که واحدِ خوانش می‌گیرد می‌گیرد؛ سومین حالت `null` (نامشخص) است. */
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

    /** یک شاهدِ واحد: فاصلۀ خطی، فاصلۀ نویسه‌ای در خطِ رقم، و خودِ واحد. */
    private data class UnitHit(
        val lineDistance: Int,
        val charDistance: Int,
        val unit: String
    )

        /** دلیل هر رد شدنِ بینایی ماشین، به فارسی؛ تا هیچ شکستی به موفقیت خالی بدل نشود. */
        val UNAVAILABLE_MESSAGES_FA: Map<VisionUnavailableReason, String> = mapOf(
            // B-45 — silent resolvers, worded by the only constant that is allowed to say so. Not an
            // internet claim: the HTTPS 443 probe may well have been open when this was produced.
            VisionUnavailableReason.DnsBlocked to
                AntiSanctionDns.DNS_FAILURE_HEADLINE_FA,
            VisionUnavailableReason.NoApiKey to
                "کلید API جِمینا ذخیره نشده است؛ برای خوانش دقیق رسید آن را در تنظیمات وارد کنید.",
            VisionUnavailableReason.NoConnectivity to
                "اینترنت یا مسیر اتصال به گوگل در دسترس نیست؛ بینایی ماشین پاسخ نداد.",
            VisionUnavailableReason.SanctionBlocked to
                "گوگل موقعیت جغرافیایی این اتصال را مسدود کرد (تحریم). دی‌ان‌اس شکن، الکترو یا ۴۰۳ را فعال کنید.",
            VisionUnavailableReason.RequestRejected to
                "گوگل درخواست بینایی ماشین را رد کرد و مبلغی از مدل گرفته نشد.",
            VisionUnavailableReason.ServerUnavailable to
                "گوگل اعلام کرد این مدل فعلاً در دسترس نیست (خطای سمتِ سرویس). این حالت معمولاً " +
                "موقتی است؛ کمی بعد دوباره امتحان کنید — هیچ مبلغی از مدل گرفته نشد.",
            VisionUnavailableReason.ImageUnavailable to
                "تصویر رسید آمادهٔ ارسال نشد؛ ممکن است کیفیت یا فرمت فایل مشکل داشته باشد.",
        )

        private val FENCE_HEAD = Regex("""^\s*(?:```|~~~)[^\n]*\n?""")
        private val FENCE_TAIL = Regex("""\n?\s*(?:```|~~~)\s*$""")

        // برچسب‌های خطای انتقالی که GeminiClient در پیام می‌گذارد؛ از همان تابع رسمی می‌آیند تا
        // هیچ‌گاه با متن دست‌نویسِ دیگری هم‌خوانی نیفتد.
        // B-45 — DnsResolutionFailed is deliberately NOT in this list. A resolver that stayed silent
        // on port 53 says nothing about the internet, and as long as it sat here it dragged the
        // DNS-only case onto the NoConnectivity sentence, which accuses the internet and the route to
        // Google. classifyVisionFailure decides DnsBlocked from that label before it ever reads this
        // list, so the verdict has nowhere else to go.
        // B-62 — the hand-typed English resolver phrase left in this list by that delivery is gone as
        // well: a message carrying it without any label was still being read as a route failure. It
        // now feeds the same DNS decision below, which runs before this list is ever consulted.
        private val CONNECTIVITY_MARKERS: List<String> = listOf(
            GeminiProbeVerdict.TimedOut,
            GeminiProbeVerdict.ConnectionFailed,
            GeminiProbeVerdict.TlsFailed,
            GeminiProbeVerdict.TransportError,
        ).map { probeFailureLabelFa(it) } + listOf(
            "failed to connect",
            "connection refused",
            "network is unreachable",
            "enetunreach",
            "connection reset",
            "no route to host",
            "read timed out",
            "socket",
            "ssl",
            "tls",
            // B-78 — the outage sentence this app composes for itself when HTTPS 443 was measured closed
            // (AntiSanctionDns.dnsFailureMessage with port443Reachable = false) is built from this constant
            // and is referenced here by name, never copied. It was not a needle at all, so that headline-less
            // message matched nothing and fell through to RequestRejected: the card blamed Google for
            // refusing a vision request that was never sent.
            // PORT_53_SILENT_DETAIL_FA is deliberately NOT added next to it. It states resolver silence,
            // which is a different fact from a dead route, so as a connectivity needle it would accuse the
            // internet of any message carrying only that detail — the very accusation B-45 and B-62 were
            // filed to stop. DNS_BLOCKED_MARKERS is consulted before this list, so leaving it out cannot
            // push a resolver message in here either. Do not add it "for symmetry": it would silently move
            // the closed B-73 case into this bucket.
            AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA,
        )

        /**
         * B-62 — the device's own English words for a resolver that answered nothing, kept as a needle
         * rather than as a connectivity marker. Internal so the guard can reference it instead of
         * retyping it; a message built only from this phrase must land on the resolver bucket.
         */
        internal const val RESOLVER_SILENCE_MARKER_EN: String = "unable to resolve host"

        /**
         * B-45 — the label GeminiClient prefixes onto a DNS-only transport failure, plus the English
         * resolver phrase above: two of the three witnesses that name resolution failed. Built from
         * the same official labeller the markers in the list above come from, so the classifier and
         * the client cannot drift apart, and no user-facing text is authored here.
         * B-73 — the third witness is this app's own headline for a silent resolver, referenced as
         * AntiSanctionDns.DNS_FAILURE_HEADLINE_FA and never copied. dnsFailureMessage() builds the
         * transport failure out of that constant and UNAVAILABLE_MESSAGES_FA shows it for the very
         * bucket this list decides, so a message carrying it is a message the app wrote itself: the
         * classifier that sorts it may not treat its own wording as a stranger. Left out, that
         * message fell through to the connectivity markers and the user was told the internet was
         * down, which is the accusation B-45 and B-62 were filed to stop.
         */
        private val DNS_BLOCKED_MARKERS: List<String> = listOf(
            probeFailureLabelFa(GeminiProbeVerdict.DnsResolutionFailed),
            RESOLVER_SILENCE_MARKER_EN,
            AntiSanctionDns.DNS_FAILURE_HEADLINE_FA,
        ).map { it.lowercase() }

        // ---- توابع خالص: بدون تصویر، بدون شبکه، تست‌شدنی روی JVM خالی -------------------------

        /**
         * هر قفس کد و هر جملهٔ افزودهٔ مدل را کنار می‌گذارد و خودِ شیء JSON را برمی‌دارد.
         * درخواست «فقط JSON» در پرامپت کافی نیست؛ مدل‌ها گاه توضیح هم می‌چسبانند.
         */
        fun stripJsonFences(text: String): String {
            val trimmed = text.trim()
            val unfenced = if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                trimmed.replace(FENCE_HEAD, "").replace(FENCE_TAIL, "").trim()
            } else {
                trimmed
            }
            val firstBrace = unfenced.indexOf('{')
            val lastBrace = unfenced.lastIndexOf('}')
            return if (firstBrace in 0 until lastBrace) {
                unfenced.substring(firstBrace, lastBrace + 1)
            } else {
                unfenced
            }
        }

        /**
         * متن پاسخ مدل را می‌خواند و اعتبارسنجی می‌کند، نه اینکه به آن اعتماد کند. نقضِ قالب و
         * مبلغ نامعتبر هر دو به [VisionScanResult.MalformedModelOutput] می‌روند، با متن خام مدل در
         * دسترس — و هرگز به یک مبلغ صفر یا ساختگی.
         */
        fun parseModelJson(text: String, gson: Gson = Gson()): VisionScanResult {
            val payload = try {
                gson.fromJson(stripJsonFences(text), GeminiReceiptPayload::class.java)
            } catch (error: Exception) {
                null
            } ?: return malformed(text, "پاسخ مدل یک شیء JSON خوانا نبود.")

            val rawText = payload.rawText.orEmpty().trim()

            val amountText = jsonTextOf(payload.amountRial)
            if (amountText.isNullOrBlank()) {
                val missing = payload.amountRial == null || payload.amountRial.isJsonNull
                if (missing && !payload.environmentalObstacle.isNullOrBlank()) {
                    return VisionScanResult.NoAmountFound(
                        engine = ReadingEngine.GeminiVision,
                        detailFa = payload.environmentalObstacle.trim(),
                        rawText = rawText,
                        // R2.3 — the same trimmed sentence travels as data beside detailFa, because
                        // the UI card must be chosen by this fact being present, never by sniffing
                        // keywords out of a string another branch fills with an exception message.
                        environmentalObstacleFa = payload.environmentalObstacle.trim(),
                    )
                }
                return malformed(
                    text,
                    if (missing) "کلید «amount_rial» در پاسخ مدل نبود."
                    else "کلید «amount_rial» عدد یا رشتهٔ خوانا نبود.",
                )
            }

            val amount = PersianNumberUtil.parseAmount(amountText)
            if (amount == null) {
                return malformed(text, "مبلغ «${PersianNumberUtil.toPersianDisplay(amountText)}» به عدد صحیح تبدیل نشد.")
            }
            val amountProblem = when {
                amount < MIN_ACCEPTED_RIAL -> "مبلغ مدل غیرمثبت است (${PersianNumberUtil.toPersianAmount(amount)} ریال)؛ این خوانش موفق نیست."
                amount > MAX_ACCEPTED_RIAL ->
                    "مبلغ مدل از سقف ${PersianNumberUtil.toPersianAmount(MAX_ACCEPTED_RIAL)} ریال بزرگ‌تر است؛ به‌احتمال زیاد یک شماره است نه مبلغ."

                else -> null
            }
            if (amountProblem != null) return malformed(text, amountProblem)

            if (rawText.isEmpty()) {
                return malformed(
                    text,
                    "مدل مبلغی گزارش کرد ولی «raw_text» رسید خالی بود؛ ادعای خوانش موفق پذیرفته نمی‌شود.",
                )
            }

            // B-68 — the amount must have a witness inside the same answer's own transcription. On the
            // measured slip the printed figure was 5,000,000 Rial while the app showed 1,247,468 Rial,
            // and that chosen number appeared nowhere in the `raw_text` the model had just written out.
            // Neither the Rial figure nor the Toman figure being in the transcription means the parser
            // has nothing to check the number against, so it says so instead of presenting it as fact.
            // B-72 — the witness must be a WHOLE digit run of the transcription, not a substring of it:
            // the key drops the thousands separators, so containment let the paper's 1,150,000 vouch for
            // an answer claiming 1,500,000 (the Toman figure 150000 sits inside 1150000), let a slip
            // printed at 15,000,000 Rial support 1,500,000 (which is that same sum in Toman, so the
            // ten-times unit error certified itself), and let a digit run belonging to another field
            // such as a card number stand in for the amount.
            // B-72 closed containment: a support figure has to EQUAL one whole digit run of the key.
            // B-75 measured that this line still asked two questions it never thought to ask. It let
            // the Toman arm of an answer claiming 1,500,000 - the run `150000` - vouch for itself from
            // a line printing 150,000 with the Rial word beside it (the tenth printed ten times larger,
            // reported back as Rial), and it let `1500000` standing alone on the slip's tracking line
            // vouch for the amount, because the runs were cut out of the whole transcription with no
            // record of which line a run came from. Both are answered line by line now, inside
            // [amountHasTranscriptionWitness].
            if (!amountHasTranscriptionWitness(
                    rawText = rawText,
                    amount = amount,
                    otherFieldValues = listOf(payload.trackingCode, payload.dateTime),
                )
            ) {
                return malformed(text, amountNotInTranscriptionProblemFa(amount))
            }

            val reportedUnitField = listOf(payload.amountUnit, payload.unit, payload.currency)
                .firstOrNull { !it.isNullOrBlank() }
                ?.trim()

            // واحدِ مبلغ دیگر از نبودِ اطلاعات بیرون نمی‌آید. پرامپت عمداً به مدل گفته در شک این کلید
            // را اصلاً ننویسد (بند ۵)، پس «کلید نبود» یعنی «مدل نگفت» — و نگفتن با «ریال است» یکی
            // نیست. تصمیم از خودِ متنِ رسید گرفته می‌شود و اگر شواهد نبود یا دو شاهد یکی نبودند،
            // خوانش نامشخص می‌ماند و UI موظف است بپرسد. [decideAmountUnit] مرجعِ این قاعده است.
            val unit = decideAmountUnit(
                reportedUnitField = reportedUnitField,
                amountText = amountText,
                rawText = rawText,
                amountLabel = payload.amountLabel?.trim()?.takeIf { it.isNotBlank() },
                amountDigits = amount.toString(),
            )

            val obstacle = payload.environmentalObstacle?.trim()?.takeIf { it.isNotEmpty() }
            val limitations = if (obstacle != null) {
                listOf("تذکر هوش مصنوعی دربارهٔ تصویر: $obstacle")
            } else {
                emptyList()
            }

            // تبدیل واحد عمداً همین‌جا انجام نمی‌شود: واحدِ گزارش‌شده بیرون داده می‌شود تا تصمیم با
            // فراخوان بماند و صفرها یک‌بار و دیدنی جابه‌جا شوند.
            return VisionScanResult.Recognised(
                ReceiptReading(
                    amountRial = amount,
                    rawText = rawText,
                    storeName = payload.storeName?.trim()?.takeIf { it.isNotEmpty() },
                    trackingCode = payload.trackingCode?.trim()?.takeIf { it.isNotEmpty() },
                    dateTime = payload.dateTime?.trim()?.takeIf { it.isNotEmpty() },
                    engine = ReadingEngine.GeminiVision,
                    modelUsed = null,
                    usageTokens = 0,
                    reportedUnitFa = unit.labelFa,
                    amountMayBeToman = unit == AmountUnit.Toman,
                    limitationsFa = limitations,
                    alternativeNumberCount = 0,
                    reportedUnit = unit,
                    // B-68 — additive: every reported value above stays exactly as the model wrote it,
                    // and this list only records which of them the transcription does not carry.
                    unverifiedFields = unverifiedTranscriptionFields(payload, rawText),
                    environmentalObstacle = obstacle,
                )
            )
        }

        /**
         * B-68 — the refusal sentence for an amount the answer cannot show. One place, so the guard
         * compares against [amountNotInTranscriptionProblemFa] instead of against a copy the test
         * retypes and keeps agreeing with.
         */
        internal fun amountNotInTranscriptionProblemFa(amount: Long): String =
            "مدل مبلغ ${PersianNumberUtil.toPersianAmount(amount)} ریال را گزارش کرد که هیچ‌جای «raw_text» در همان پاسخ پیدا نمی‌شود؛ ادعای خوانش موفق پذیرفته نمی‌شود."

        /**
         * B-68 — the comparison key for "is this in the text the model read?". Persian and Arabic
         * digits become Latin ([PersianNumberUtil.toEnglishDigits]), the thousands marks a model
         * sprinkles inside a number are dropped (the ASCII comma, U+066C, U+060C), the Persian decimal
         * mark U+066B becomes a dot, ZWNJ and Latin letter case stop mattering. Spaces and hyphens are
         * kept on purpose: dropping them wholesale would weld two neighbouring numbers into one bigger
         * number and let an unrelated digit pair "support" an amount that was never transcribed.
         * [transcriptionDigitRuns] re-joins a space ONLY where it sits exactly in a thousands group
         * ([GROUPED_FIGURE_WITH_SPACES]), which is the B-75 measurement of what a grouped figure really
         * looks like; this key itself stays space-keeping for every other caller.
         */
        internal fun transcriptionKey(text: String): String =
            PersianNumberUtil.toEnglishDigits(text)
                .lowercase()
                .filterNot { it == ',' || it == '\u066C' || it == '\u060C' || it == '\u200C' }
                .replace('\u066B', '.')

        /**
         * B-68 — the figures a `raw_text` may carry as support for [amount] Rial: the Rial number
         * itself, and the Toman one. When the Rial residue is zero the Toman figure is `amount / 10`;
         * when it is not, a slip written in Toman shows the sub-Toman digit after a decimal mark, and
         * that spelling is matched as written (so "124746.8" supports 1247468 Rial, which is the same
         * number). A receipt that transcribes neither form supports neither claim.
         *
         * B-75 — the second element is the one that needs a witness in the OTHER direction too. Almost
         * every Rial figure is divisible by ten, so `amount / 10` is offered on nearly every slip, and
         * the paper legitimately shows that smaller number whenever it prices in Toman. It is also
         * exactly what a ten-times-too-small transcription shows, so the arm alone proves nothing:
         * [amountHasTranscriptionWitness] only lets it stand when the line carrying it names Toman.
         */
        internal fun amountSupportFigures(amount: Long): List<String> =
            if (amount % 10L == 0L) listOf(amount.toString(), (amount / 10L).toString())
            else listOf(amount.toString(), "${amount / 10L}.${amount % 10L}")

        /**
         * B-72 — the whole numbers a `raw_text` actually shows, each one exactly as [transcriptionKey]
         * leaves it. A support figure counts only when it EQUALS one of these, so a longer neighbour
         * (1,150,000 for 1,500,000), a ten-times figure (15,000,000 for 1,500,000) and the digits of an
         * unrelated field (a card number that happens to contain them) all stop being witnesses, while a
         * figure printed whole on the slip — in either currency spelling, in Persian or Arabic-Indic
         * digits, with or without grouping marks — still is.
         *
         * Deliberately taken from the output of [transcriptionKey] and never from `raw_text`: the key has
         * already folded the thousands marks away, so cutting the runs out of the raw text splits a
         * grouped Persian figure at U+066C into pieces and leaves a correct reading with no witness.
         * That mistake is measured in the row's evidence.
         *
         * B-75 — "with or without grouping marks" now covers the space spelling too, because the amount
         * field itself parses it ([PersianNumberUtil.parseAmount] drops spaces) and the guard refusing
         * `1 500 000` for a paper printing 1,500,000 was the third measured failure of that row. The
         * weld is bounded by [GROUPED_FIGURE_WITH_SPACES]: a run is joined only where the spaces sit
         * exactly where a thousands group puts them, so two numbers printed side by side ("1500 000",
         * "1403 0712") are never fused into one bigger number and nothing fuses across a line break.
         * Equality with a whole run is what carries the containment rule, and the weld re-tokenises
         * that equality without relaxing it: `1 150 000` becomes the single run `1150000`, which equals
         * neither arm of 1,500,000, and `15 000 000` becomes `15000000`, which is refused the same way.
         */
        internal fun transcriptionDigitRuns(rawText: String): Set<String> =
            KEY_DIGIT_RUN.findAll(weldGroupedFigures(transcriptionKey(rawText)))
                .mapTo(mutableSetOf<String>()) { it.value }

        /**
         * B-75 item 2 — does this answer's own transcription carry a witness for [amount], asked line by
         * line instead of over the whole text. Four questions, in this order:
         *
         *  1. a run equal to the amount itself is a witness, as it always was;
         *  2. B-75 F-01 — a run equal to the Toman arm (`amount / 10`, or the quotient-and-remainder
         *     tail) is a witness ONLY where the paper prices that line in Toman. The arm exists because
         *     a Toman slip is transcribed in Toman, and it was being satisfied by a Rial line printed
         *     one tenth of the claimed figure, which is the oldest wrong-figure class in this app
         *     (register row B-11) arriving mirrored. A line that says Rial, says no unit, or says both,
         *     refuses;
         *  3. B-75 F-02 — a run that is one of the DIGIT RUNS of another reported field
         *     (`tracking_code`, `date_time`) is not evidence unless the same digits also stand on a
         *     line that names a unit beside them, so a tracking line, a date line or one group of a
         *     spaced card number stops vouching for an amount while a slip whose amount and tracking
         *     code happen to be the same digits keeps its reading. The other field is compared by
         *     its runs ([transcriptionDigitRuns]) and never by its whole value: a date written
         *     `1403/07/12 14:30` is no run at all, so as whole values that drop could never fire.
         *  4. R2.1 — a line that SPELLS the claimed figure in words (prompt item 7's self-correction:
         *     the paper writes the amount as حروف while the model read it as digits) is a witness too,
         *     under three conditions that all hold per line — the match is a WHOLE space-delimited
         *     phrase, never a piece of a longer spelled one; it does not sit immediately beside the
         *     chunk-joiner « و » with which [PersianNumberUtil.numberToPersianWords] extends phrases;
         *     and the line prices the arm it certifies, on the same two-word vocabulary
         *     [unitBesideRun] reads (see [lineVerbalUnit]).
         *
         * R2.2 — the real promise of this function, replacing the sentence it used to carry ("every
         * branch here can only REMOVE a witness, never add one", untrue since round 1 shipped the
         * words arm): the digit rules can only remove, exactly as B-72 and B-75 left them, while the
         * words arm ADDS a witness for one figure only — the figure the paper itself spells out.
         * It may certify a reading the digits alone would refuse; it may never make a figure the
         * slip neither prints nor writes in words look right, and it may never let a longer spelled
         * amount vouch for a shorter claimed one or a Toman-priced line vouch for a Rial arm.
         */
        internal fun amountHasTranscriptionWitness(
            rawText: String,
            amount: Long,
            otherFieldValues: List<String?>,
        ): Boolean {
            // R2.1 — the two verbal spellings are computed once here and then asked PER LINE inside
            // the loop below. Round 1 ran them over the WHOLE rawText with a plain contains and no
            // currency word asked for, before any line scoping: a slip spelling its Rial figure of a
            // claimed tenth, or one word of a longer spelled figure, certified claims the digit rules
            // had always refused (rows B-11/B-75 F-01 arriving through the words door).
            val verbalRial = if (amount > 0L) PersianNumberUtil.numberToPersianWords(amount) else null
            val verbalToman = if (amount >= 10L) PersianNumberUtil.numberToPersianWords(amount / 10L) else null

            val figures = amountSupportFigures(amount)
            val amountFigure = figures.first()
            val tomanFigures = figures.drop(1).toSet()
            val otherFields = otherFieldValues.flatMapTo(mutableSetOf<String>()) { value -> transcriptionDigitRuns(value.orEmpty()) }

            for (line in rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
                // B-81 - one mechanism for every spelling. The run below is cut from the normalised
                // line, so the unit word is looked for in that same form: handed the raw line, a
                // grouped figure ('150,000') holds no copy of the run ('150000'), the helper cannot
                // place the figure, and the line is refused for a reason that has nothing to do with
                // the rule above it - measured as the difference between two runs of the same break.
                val witnessLine = weldGroupedFigures(transcriptionKey(line))
                val runsOnLine = transcriptionDigitRuns(line)
                // Does the LINE name a currency at all? That is the difference between a line of
                // unrelated figures (a card number in groups, a phone number with its area code --
                // never priced) and a line that shows the same amount twice, once in Rial and once
                // in Toman. The unit LOOKED UP beside this run cannot answer it: on a line naming
                // both words it is deliberately null (B-80), which would have refused the ordinary
                // "1,500,000 Rial (150,000 Toman)" layout for the wrong reason -- measured
                // 2026-10-15 by the fixture written for it.
                val lineNamesUnit =
                    TOMAN_UNIT_TOKENS.any { witnessLine.contains(it, ignoreCase = true) } ||
                        RIAL_UNIT_TOKENS.any { witnessLine.contains(it, ignoreCase = true) }
                // R2.1 rule 3 — the words arm is priced by THIS line's own currency word, on the same
                // two token lists [unitBesideRun] reads and looked up on the same normalised line the
                // digit arm sees (B-81's one-mechanism rule), so words and digits cannot drift into
                // two different scanners: the Rial spelling wants a line that never names Toman
                // (naming nothing prices it too - a spelled figure with no unit word beside it is
                // not the mirrored tenth), the Toman spelling wants a line naming Toman and never
                // Rial, and a line naming both words ([AmountUnit.Unknown], ambiguous paper) prices
                // neither. The phrase itself is compared on the RAW line, because the key drops the
                // ZWNJ and the commas that ARE the word boundaries for a figure spelled in words.
                val verbalUnit = lineVerbalUnit(witnessLine)
                if (verbalRial != null && (verbalUnit == AmountUnit.Rial || verbalUnit == null) &&
                    lineCarriesVerbalAsWholePhrase(line, verbalRial)
                ) return true
                if (verbalToman != null && verbalUnit == AmountUnit.Toman &&
                    lineCarriesVerbalAsWholePhrase(line, verbalToman)
                ) return true
                for (run in runsOnLine) {
                    val unit = unitBesideRun(run, witnessLine)
                    if (run == amountFigure) {
                        if (run in otherFields && unit == null) continue
                        // B-75 F-02, the second half the register never shipped: a LINE that carries
                        // more than one figure is a list, not an amount line - a card number printed
                        // in groups, a phone number with its area code - so its runs do not vouch for
                        // the amount UNLESS the line names a currency (see lineNamesUnit). Measured
                        // red on 2026-10-15 by the fixtures that fed those two shapes through this
                        // function. Only the amount arm: the tenth arm is already priced by the
                        // unit word beside its own run.
                        // ... unless the line names a currency anywhere on it (see lineNamesUnit).
                        // Line presence is the exemption, and it is deliberate: on a line that names
                        // BOTH currencies the unit looked up beside this run is deliberately null
                        // (B-80), which would refuse the ordinary "1,500,000 Rial (150,000 Toman)"
                        // layout for the wrong reason. The risk this accepts is a card or phone line
                        // that also carries a currency word, where the word itself is meant to price
                        // the amount -- so B-71 (should such a figure be savable at all?) is the open
                        // question, and the guard is refusing the rest.
                        if (runsOnLine.size > 1 && !lineNamesUnit) continue
                        return true
                    }
                    if (run in tomanFigures && unit == AmountUnit.Toman) return true
                }
            }
            return false
        }

        /**
         * B-75 — the unit word printed beside this run, on the one line the run was cut from, or `null`
         * when that line names no unit or names either word TWICE (B-80: presence decides, because the
         * helper itself answers the nearer of two, which a measured fixture caught vouching for a claim
         * ten times the printed figure). [nearestUnitIn] is handed the
         * line as its whole window on purpose: given the full transcription it walks outward by line
         * distance, and a Toman word some lines away would then vouch for a figure the paper never
         * priced in Toman — the exact thing this check exists to stop. Same two-word vocabulary and the
         * same tie-means-unknown rule as [decideAmountUnit], so the guard and the unit decision cannot
         * drift into two different scanners.
         */
        private fun unitBesideRun(run: String, line: String): AmountUnit? {
            // B-80 - measured, not assumed: the helper below answers the unit word that sits CLOSER
            // to the figure, so a line printing both words used to resolve to whichever one happened
            // to be nearer. Feeding "amount payable: 150,000 <toman> (<rial> for the tax)" at
            // 1,500,000 through the shipped parser vouched for the tenth arm that way. A line that
            // prices its figure twice is ambiguous paper, and an ambiguous line is not a witness.
            val seesToman = TOMAN_UNIT_TOKENS.any { line.contains(it, ignoreCase = true) }
            val seesRial = RIAL_UNIT_TOKENS.any { line.contains(it, ignoreCase = true) }
            if (seesToman && seesRial) return null
            return when (nearestUnitIn(run, listOf(line), 0)) {
                TOMAN_UNIT_FA -> AmountUnit.Toman
                RIAL_UNIT_FA -> AmountUnit.Rial
                else -> null
            }
        }

        /**
         * R2.1 rule 3 — the currency word this line prices, for the verbal arm only. Built from the
         * same two token lists [unitBesideRun] consults, and handed the same normalised line the
         * digit arm sees, so the words arm and the digit arm are one scanner. The answer differs
         * from [unitBesideRun]'s on purpose: `null` here means the line names NO currency word,
         * which still carries the Rial arm (a slip spelling its amount out without writing "Rial" is
         * not claiming a tenth), while a line naming BOTH words returns [AmountUnit.Unknown] —
         * ambiguous paper prices neither arm, the B-80 rule kept.
         */
        private fun lineVerbalUnit(line: String): AmountUnit? {
            val seesToman = TOMAN_UNIT_TOKENS.any { line.contains(it, ignoreCase = true) }
            val seesRial = RIAL_UNIT_TOKENS.any { line.contains(it, ignoreCase = true) }
            return when {
                seesToman && seesRial -> AmountUnit.Unknown
                seesToman -> AmountUnit.Toman
                seesRial -> AmountUnit.Rial
                else -> null
            }
        }

        /**
         * R2.1 rules 1 and 2 — does this one line carry [verbal] as a WHOLE space-delimited phrase,
         * never as a piece of a longer spelled figure? ZWNJ becomes a space and whitespace runs
         * collapse before the words are compared, so the match starts and ends on a space boundary;
         * and it must not sit immediately after or immediately before [VERBAL_CHUNK_JOINER] — that is
         * how [PersianNumberUtil.numberToPersianWords] extends a phrase, so the words of a longer
         * amount (پانصد هزار + joiner + دویست) must never vouch for a shorter claimed one (پانصد),
         * the same class of hole B-72 closed for digits. A blank spelling and
         * [PersianNumberUtil.UNSUPPORTED_SCALE_MARKER] (a figure past the words table) certify nothing.
         */
        private fun lineCarriesVerbalAsWholePhrase(line: String, verbal: String): Boolean {
            if (verbal.isBlank() || verbal == PersianNumberUtil.UNSUPPORTED_SCALE_MARKER) return false
            val phrase = verbalPhraseTokens(verbal)
            val lineWords = verbalPhraseTokens(line)
            if (phrase.isEmpty() || lineWords.size < phrase.size) return false
            for (start in 0..lineWords.size - phrase.size) {
                if (lineWords.subList(start, start + phrase.size) != phrase) continue
                if (start > 0 && lineWords[start - 1] == VERBAL_CHUNK_JOINER) continue
                if (start + phrase.size < lineWords.size && lineWords[start + phrase.size] == VERBAL_CHUNK_JOINER) continue
                return true
            }
            return false
        }

        /**
         * R2.1 — a line or a verbal spelling cut into whole words for the phrase comparison. ZWNJ
         * first becomes a space: it is a half-space inside a word, and a slip's words may be typed
         * either joined with it or with a real space, so both must reach the same token list.
         */
        private fun verbalPhraseTokens(text: String): List<String> =
            text.replace('\u200C', ' ').replace(VERBAL_SPACES, " ").trim().split(" ")

        private val VERBAL_SPACES = Regex("\\s+")

        /**
         * R2.1 rule 1 — the chunk-joiner [PersianNumberUtil.numberToPersianWords] writes between its
         * phrases (" و ", U+0648 as one whole token). Written as an escape and not typed, on the same
         * rule as [TRUNCATED_ANSWER_PROBLEM_FA]: this project's tooling has been measured silently
         * corrupting Persian on write, so this rule's one codepoint stays pure ASCII in the source.
         */
        private const val VERBAL_CHUNK_JOINER = "\u0648"

        /**
         * B-72 — one number inside a [transcriptionKey] result: digits, and at most one decimal tail (the
         * dot U+066B became, which is how a Toman figure with its sub-Toman digit reaches the key).
         * [AMOUNT_DIGIT_RUN] is not reused for this: it was written for lines of raw text, where the
         * paper's own grouping marks are still present, and it lets any of them sit inside a number — on
         * the key only the decimal dot can, and treating runs there as anything looser would let two
         * numbers printed side by side count as one.
         */
        private val KEY_DIGIT_RUN = Regex("""\d+(?:\.\d+)?""")

        /**
         * B-75 item 3 — one figure whose thousands groups are separated by spaces instead of commas:
         * 1-3 digits, then one or more groups of a single space and EXACTLY three digits, with no digit
         * on either side. Anchored both ways on purpose, so the separator only counts as grouping when
         * the result is a well-formed number: "1500 000", "1403 0712" and "1 500 0007" hold no match at
         * all and stay separate runs, and a newline is not in the space class, so nothing welds two
         * lines into one figure. Written as an ordinary string (not a raw one) because the two non-breaking
         * spaces travel as codepoints, which is also how this file keeps Persian text out of the source:
         * U+00A0 and U+202F are the spellings a model puts inside a grouped Persian figure, and a plain
         * U+0020 is the one the measured failure used.
         */
        private val GROUPED_FIGURE_WITH_SPACES =
            Regex("(?<!\\d)\\d{1,3}(?:[ \u00A0\u202F]\\d{3})+(?!\\d)")

        /**
         * B-75 — the key's text with every [GROUPED_FIGURE_WITH_SPACES] figure squeezed down to its
         * digits, so the run extractor sees the number the line shows rather than three numbers. Only
         * [transcriptionDigitRuns] uses this: [transcriptionKey] still keeps spaces and hyphens for the
         * field check below, where a store name or a date is not a number and a fused value would only
         * hide an invention.
         */
        private fun weldGroupedFigures(keyText: String): String =
            GROUPED_FIGURE_WITH_SPACES.replace(keyText) { match -> match.value.filter { it.isDigit() } }

        /**
         * B-68 — which reported fields the transcription does not carry, named by the JSON keys the
         * prompt asks for. Nothing is removed or blanked here: the screen still shows what the model
         * returned, and only the support becomes visible. A field the model left out is not listed,
         * because an absent claim needs no refusal.
         *
         * One rule per field, because the three values are not the same kind of thing. A
         * `tracking_code`, and a `date_time` whose normalised key is nothing but digits, ARE
         * numbers: they must equal one whole run of [transcriptionDigitRuns] — the same whole-run
         * rule the amount guard above uses. Containment let the printed run `1234567` vouch for a
         * claimed `123456`, which is a shorter number that exists nowhere on the paper.
         * `store_name` keeps containment on purpose: a shop name is not a number and has no run to
         * be equal to, so a whole-run rule there would refuse every correctly read name. A
         * `date_time` that still carries its slashes or its clock keeps containment too, because
         * its key is a sentence of digits rather than one figure.
         */
        internal fun unverifiedTranscriptionFields(payload: GeminiReceiptPayload, rawText: String): List<String> {
            val transcription = transcriptionKey(rawText)
            val digitRuns = transcriptionDigitRuns(rawText)
            val fields = listOf(
                "store_name" to payload.storeName,
                "tracking_code" to payload.trackingCode,
                "date_time" to payload.dateTime,
            )
            return fields.mapNotNull { (fieldName, value) ->
                val key = transcriptionKey(value?.trim().orEmpty())
                if (key.isEmpty()) return@mapNotNull null
                val carried = when {
                    fieldName == "tracking_code" -> key in digitRuns
                    fieldName == "date_time" && key.all { it.isDigit() } -> key in digitRuns
                    else -> transcription.contains(key)
                }
                if (carried) null else fieldName
            }
        }

        /**
         * B-44 — the two spellings this endpoint has been measured using for "it ran out of room":
         * `LENGTH` on the candidate, `MAX_TOKENS` in the raw witness lines. Anything else, `STOP`
         * above all, means the body arrived whole, so [parseModelJson] decides on its own.
         */
        val TRUNCATION_FINISH_REASONS: Set<String> = setOf("LENGTH", "MAX_TOKENS")

        /** Pure: does this `finishReason` say the visible body was cut, rather than finished. */
        fun finishReasonTruncates(finishReason: String?): Boolean =
            finishReason != null &&
                TRUNCATION_FINISH_REASONS.any { it.equals(finishReason.trim(), ignoreCase = true) }

        /**
         * What a cut answer says about itself, as the ceiling's own words plus the reason Google
         * returned. The sentence is written as codepoint escapes on purpose: this project's tooling
         * has been measured silently corrupting Persian on write, so the source line stays pure
         * ASCII and the suite judges it by codepoints — never against a copy a test retyped.
         */
        private const val TRUNCATED_ANSWER_PROBLEM_FA =
            "\u067e\u0627\u0633\u062e \u0645\u062f\u0644 \u0628\u0647 \u0633\u0642\u0641 \u062a\u0648\u06a9\u0646 \u0631\u0633\u06cc\u062f \u0648 \u0646\u0635\u0641\u0647 \u0645\u0627\u0646\u062f"

        /** The wording production builds for a cut answer; tests compare against this, not a copy. */
        internal fun truncatedAnswerProblemFa(finishReason: String): String =
            "$TRUNCATED_ANSWER_PROBLEM_FA (finishReason=$finishReason)"

        /**
         * B-44 — the whole decision for an answer that came back with text, kept out of [onModelText]
         * so the cut-at-the-ceiling branch is judgeable on a bare JVM. A body the token ceiling ate is
         * reported as that, and never as the generic "the model's answer was not a readable JSON
         * object" complaint: that sentence told the user the model had written garbage when Google had
         * in fact said "out of room", and the amount the model had read correctly was thrown away.
         * The local fallback is untouched either way — [onModelText] still attaches it to the
         * malformed branch, which is where a cut answer now lands.
         */
        fun parseModelAnswer(answer: GeminiResult.Success, gson: Gson = Gson()): VisionScanResult {
            val reason = answer.finishReason
            if (finishReasonTruncates(reason)) {
                return malformed(answer.text, truncatedAnswerProblemFa(reason.orEmpty().trim()))
            }
            return parseModelJson(answer.text, gson)
        }

        /**
         * واحدِ مبلغ، به همین ترتیب و بدون حدس. حالتِ سوم ([AmountUnit.Unknown]) عمدی است:
         *
         *  ۱) کلیدِ واحدِ پاسخ مدل (`amount_unit`، و در ادامه `unit` و `currency`) اگر واژهٔ واحد
         *     داشت: «تومان»/`Toman`/`TMN` → [AmountUnit.Toman]، «ریال»/`Rial`/`IRR` → [AmountUnit.Rial].
         *  ۲) خودِ رشتهٔ مبلغ؛ `"۱۵۰,۰۰۰ تومان"` یک ادعای واحد است.
         *  ۳) اگر ۱ و ۲ هر دو واحد گفتند و یکی نبودند → [AmountUnit.Unknown]. دو شاهدِ مخالف شاهد
         *     نیست؛ برنده کردنِ یکی به‌خاطر ترتیبِ فهرست، حدس است.
         *  ۴) اگر هیچ‌کدام نگفتند — که حالتِ همیشگی است، چون پرامپت در شک کلید را نمی‌خواهد —
         *     `raw_text` و برچسبِ مبلغ جست‌وجو می‌شوند و نزدیک‌ترین واژهٔ واحد به رقم برنده است
         *     ([nearestUnitIn]، همان واژه‌نامهٔ هر دو موتور). دو شاهدِ هم‌فاصله
         *     یا هیچ شاهد → [AmountUnit.Unknown].
         *
         * خالص و تست‌شدنی روی JVM خالی؛ نه شبکه، نه تصویر.
         */
        fun decideAmountUnit(
            reportedUnitField: String?,
            amountText: String,
            rawText: String,
            amountLabel: String? = null,
            amountDigits: String? = null,
        ): AmountUnit {
            val fromField = unitWordOf(reportedUnitField)
            val fromAmount = unitWordOf(amountText)
            return when {
                fromField != null && fromAmount != null && fromField != fromAmount -> AmountUnit.Unknown
                fromField != null -> fromField
                fromAmount != null -> fromAmount
                else -> unitFromReceiptText(amountText, rawText, amountLabel, amountDigits)
            }
        }

        /**
         * واحدِ این رشته، یا `null` وقتی رشته چیزی نمی‌گوید. هر دو واژه در یک رشته هم `null` است؛
         * «ریال یا تومان» واحد را تعیین نمی‌کند و پیش‌فرضِ بی‌شاهد هم ندارد.
         */
        private fun unitWordOf(text: String?): AmountUnit? {
            if (text.isNullOrBlank()) return null
            val toman = TOMAN_UNIT_TOKENS.any { text.contains(it, ignoreCase = true) }
            val rial = RIAL_UNIT_TOKENS.any { text.contains(it, ignoreCase = true) }
            return when {
                toman && rial -> null
                toman -> AmountUnit.Toman
                rial -> AmountUnit.Rial
                else -> null
            }
        }

        /**
         * واحد از متنِ رسید. خطی که همان رقم در آن چاپ شده («برچسبِ مبلغ») از همه نزدیک‌تر است و
         * برچسبِ جداگانهٔ پاسخ مدل هم به همان خط می‌چسبد؛ واژهٔ واحدِ دورتر از آن خط شمرده می‌شود،
         * ولی هرگز بر خطِ خودِ رقم غلبه نمی‌کند. رقم در متن پیدا نشد (مدل مبلغ را بازنویسی کرده)،
         * کلِ متن یک پنجره می‌شود: دو واژه → نامشخص.
         */
        private fun unitFromReceiptText(
            amountText: String,
            rawText: String,
            amountLabel: String?,
            amountDigits: String?,
        ): AmountUnit {
            val digits = amountDigits?.takeIf { it.isNotEmpty() } ?: digitsOnly(amountText)
            val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            var anchor = -1
            var anchorToken: String? = null
            if (digits.isNotEmpty()) {
                for ((index, line) in lines.withIndex()) {
                    val match = AMOUNT_DIGIT_RUN
                        .findAll(PersianNumberUtil.toEnglishDigits(line))
                        .firstOrNull { digitsOnly(it.value) == digits }
                    if (match != null) {
                        anchor = index
                        anchorToken = match.value
                        break
                    }
                }
            }
            val window = if (anchor >= 0) {
                lines.mapIndexed { index, line ->
                    if (index == anchor && !amountLabel.isNullOrBlank()) "$amountLabel $line" else line
                }
            } else {
                listOf(listOfNotNull(amountLabel, rawText.takeIf { it.isNotBlank() }).joinToString(" "))
            }
            val word = nearestUnitIn(
                amountText = anchorToken ?: amountText,
                lines = window,
                anchorLineIndex = if (anchor >= 0) anchor else 0,
            )
            return when (word) {
                TOMAN_UNIT_FA -> AmountUnit.Toman
                RIAL_UNIT_FA -> AmountUnit.Rial
                else -> AmountUnit.Unknown
            }
        }

        /** رقم‌های یک متن، با ارقام فارسی و عربیِ تبدیل‌شده و بدون هیچ جداکننده‌ای. */
        private fun digitsOnly(text: String): String =
            PersianNumberUtil.toEnglishDigits(text).filter { it.isDigit() }

        /** خانۀ یک عدد در خط: رقم‌ها با جداکننده‌های فارسی و لاتینِ هزارگان و ممیز. */
        private val AMOUNT_DIGIT_RUN = Regex("""\d[\d.,،٬٫]*\d+|\d+""")

        /**
         * پیام خطای GeminiClient را به دلیل دسته‌بندی می‌کند. تحریم همیشه اول است و هرگز به
         * «مدل جواب نداد» تبدیل نمی‌شود؛ نبودِ کلید هم پیش از فراخوانی، جدا بررسی می‌شود.
         */
        /**
         * T-30 — the status Google answered with decides the bucket before any keyword does. A 503
         * measured on the SM-A155F («This model is currently experiencing high demand») used to be
         * announced as «Google refused the request», which blames the user's key for Google's
         * capacity; and a timeout with no status at all is still reported as a route problem.
         */
        fun classifyVisionFailure(
            messageFa: String?,
            isSanctionBlocked: Boolean,
            httpCode: Int? = null,
        ): VisionUnavailableReason {
            if (isSanctionBlocked) return VisionUnavailableReason.SanctionBlocked
            if (httpCode != null && httpCode in 500..599) return VisionUnavailableReason.ServerUnavailable
            val message = messageFa?.lowercase()?.trim().orEmpty()
            if (message.isEmpty()) return VisionUnavailableReason.RequestRejected

            // B-45 — decided before the connectivity markers, and not by them: the resolver needles are
            // the only witness a name lookup failed, and that is a different fact from "the internet
            // is gone". Sanction and the 5xx status above keep priority exactly as they were.
            // B-62 — both needles answer here, so an unlabelled English resolver phrase can never fall
            // through to the marker scan and pick up the internet accusation.
            if (DNS_BLOCKED_MARKERS.any { marker -> message.contains(marker) }) {
                return VisionUnavailableReason.DnsBlocked
            }

            val isConnectivity = CONNECTIVITY_MARKERS.any { marker -> message.contains(marker.lowercase()) }
            return if (isConnectivity) {
                VisionUnavailableReason.NoConnectivity
            } else {
                VisionUnavailableReason.RequestRejected
            }
        }

        private fun malformed(raw: String, problemFa: String): VisionScanResult =
            VisionScanResult.MalformedModelOutput(raw = raw, problemFa = problemFa)

        /**
         * متنِ فیلد مبلغ را بیرون می‌دهد. یک شیء یا آرایه عمداً null می‌شود: از دل `{"rial":1500000}`
         * رقم درآوردن، اعتماد کردن است نه اعتبارسنجی.
         */
        private fun jsonTextOf(element: JsonElement?): String? = when {
            element == null || !element.isJsonPrimitive -> null
            element.asJsonPrimitive.isString -> element.asString
            else -> element.toString()
        }
    }
}

/** Which engine produced a result — the label the screen must show honestly. */
enum class ReadingEngine {
    GeminiVision;

    val labelFa: String
        get() = when (this) {
            GeminiVision -> "بینایی ماشین گوگل"
        }
}

/** چرا بینایی ماشین اصلاً جواب قطعی نداد. */
enum class VisionUnavailableReason {
    NoApiKey,
    NoConnectivity,
    SanctionBlocked,
    RequestRejected,

    /** T-30 — Google itself said it cannot serve this right now (a 5xx). */
    ServerUnavailable,
    ImageUnavailable,

    /**
     * B-45 — the resolvers the anti-sanction route picked never answered on port 53. This is NOT
     * [NoConnectivity]: on the measured network the same failure sat next to an open HTTPS port 443,
     * so nothing here proves the internet or the route to Google is gone. The sentence is
     * [AntiSanctionDns.DNS_FAILURE_HEADLINE_FA] by reference, never a copy, because that constant is
     * the one place this fact is allowed to be worded.
     */
    DnsBlocked,
}

/**
 * واحدِ پولِ یک خوانش، با حالتِ سومِ «نمی‌دانم».
 *
 * [Unknown] یک مقدارِ واقعی است نه جای‌خالی: یعنی نه پاسخ مدل، نه رشتهٔ مبلغ، نه متنِ رسید واحد را
 * گفتند (یا دو شاهدِ مخالف گفتند). مصرف‌کننده در این حالت باید بپرسد — «ریال» فرض کردن همان خطای
 * ده‌برابری است که کل اپ برای بستنِ آن نوشته شده.
 */
enum class AmountUnit {
    Rial,
    Toman,
    Unknown;

    /** واژه‌ای که کاربر می‌بیند: همان سه‌واژه‌ای که در سراسر برنامه چاپ می‌شود. */
    val labelFa: String
        get() = when (this) {
            Rial -> ReceiptVisionScanner.RIAL_UNIT_FA
            Toman -> ReceiptVisionScanner.TOMAN_UNIT_FA
            Unknown -> ReceiptVisionScanner.UNKNOWN_UNIT_FA
        }

    companion object {
        /** واژهٔ واحدِ گزارش‌شدهٔ موتور محلی: همان دو املا، و هر چیز دیگر یعنی نامشخص. */
        fun fromUnitWord(unitWord: String?): AmountUnit = when (unitWord?.trim()) {
            ReceiptVisionScanner.TOMAN_UNIT_FA -> Toman
            ReceiptVisionScanner.RIAL_UNIT_FA -> Rial
            else -> Unknown
        }

        /**
         * پلِ سازگاری با دو فیلد قدیمیِ [ReceiptReading]. خوانندۀ بدونِ واحد (`reportedUnitFa = null`)
         * نامشخص می‌شود، نه ریال؛ ادعای تومان (`amountMayBeToman`) همان‌جا تومان می‌ماند.
         */
        fun fromLegacy(reportedUnitFa: String?, amountMayBeToman: Boolean): AmountUnit = when {
            amountMayBeToman -> Toman
            reportedUnitFa.isNullOrBlank() -> Unknown
            else -> fromUnitWord(reportedUnitFa)
        }
    }
}

/**
 * S-05 — حالتِ گواهیِ یک مبلغ: آیا یک خوانش پشتِ آن است، دو خوانشِ مستقل که یکی شدند، دو خوانشِ
 * ناهم‌رأی، یا مبلغی که پیش از هر نمایش «قطعی» باید همان کاربر دستی تأییدش کند.
 *
 * [Single] حالتِ پیش‌فرض و حالتِ شاهدِ دومِ نپاسخیده است؛ UI تنها برای
 * [DualDisagree] و [NeedsManualConfirm] باید بنر بگذارد و ذخیره را ببندد.
 */
enum class WitnessState {
    Single,
    Dual,
    DualDisagree,
    NeedsManualConfirm,
}

/**
 * S-05 — حکمِ مقایسۀ دو شاهد. بدونِ هیچ رواداری: مساوی یعنی مساوی، و خطای ده‌برابری هرگز
 * «هم‌رأیی» خوانده نمی‌شود.
 */
enum class WitnessVerdict {
    Agree,
    Disagree,
}

/**
 * یک خوانشِ رسیدِ تصمیم‌گرفته‌شده. [amountRial] همان عددی است که موتور گزارش کرده و هیچ‌جا واحد آن
 * ضرب یا تقسیم نشده است؛ [reportedUnit] می‌گوید این عدد چه واحدی دارد — و می‌تواند
 * [AmountUnit.Unknown] باشد. در آن حالت فراخوان هیچ‌طور نمی‌تواند ریال فرض کند و باید بپرسد.
 *
 * [reportedUnitFa] و [amountMayBeToman] برای سازگاری با فراخوان‌های پیشین مانده‌اند و از
 * [reportedUnit] خوانده می‌شوند: «نامشخص» رشتهٔ واحدش است و `amountMayBeToman` تنها وقتی برقرار است
 * که واحد قطعی تومان باشد.
 */
data class ReceiptReading(
    val amountRial: Long,
    val rawText: String,
    val storeName: String?,
    val trackingCode: String?,
    val dateTime: String?,
    val engine: ReadingEngine,
    val modelUsed: String?,
    val usageTokens: Int,
    val reportedUnitFa: String?,
    val amountMayBeToman: Boolean,
    val limitationsFa: List<String>,
    val alternativeNumberCount: Int,
    val reportedUnit: AmountUnit = AmountUnit.fromLegacy(reportedUnitFa, amountMayBeToman),
    /**
     * B-68 — the JSON field names (`store_name`, `tracking_code`, `date_time`) whose reported value is
     * not in the answer's own `raw_text`. Values are never removed or blanked: the screen still shows
     * what the model returned, and this list only records which of them has no witness in the
     * transcription. An empty list means every field the model filled in appears in the text it read.
     */
    val unverifiedFields: List<String> = emptyList(),
    val environmentalObstacle: String? = null,
    /**
     * S-05 — additive, last. چه چیزی پشتِ این مبلغ ایستاده: یک خوانش، دو خوانشِ هم‌رأی، دو خوانشِ
     * ناهم‌رأی، یا مبلغی بالای آستانه که پیش از ذخیره تأییدِ دستی می‌خواهد.
     */
    val witnessState: WitnessState = WitnessState.Single,
) {
    /** واحد روشن نشده: پرسیدن، نه فرض کردن. */
    val unitIsUnknown: Boolean get() = reportedUnit == AmountUnit.Unknown
}

/**
 * هر نتیجه‌ای که این موتور واقعاً می‌تواند بدهد. هیچ شکستی به موفقیت خالی تبدیل نمی‌شود: نبودِ
 * کلید، نبودِ شبکه، تحریم، پاسخ بی‌قالب و نبودِ مبلغ، هر کدام شاخهٔ خودشان را دارند.
 */
sealed class VisionScanResult {

    /** The model reported one decisive amount. */
    data class Recognised(val reading: ReceiptReading) : VisionScanResult()

    /** بینایی ماشین قابل مشاوره نبود: کلید نبود، شبکه نبود، یا گوگل تحریم کرد. */
    data class VisionUnavailable(
        val reason: VisionUnavailableReason,
        val detailFa: String,
    ) : VisionScanResult() {
        /** پیام کوتاه و ثابت همان دلیل؛ [detailFa] حرفِ خودِ گوگل است. */
        val messageFa: String get() = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA[reason] ?: detailFa
    }

    /** مدل پاسخ داد ولی قالب SPEC.md §2.1 بند ۳ را نقض کرد؛ متن خام برای عیب‌یابی می‌ماند. */
    data class MalformedModelOutput(
        val raw: String,
        val problemFa: String? = null,
    ) : VisionScanResult()

    /** هیچ مبلغی گرفته نشد. پایانِ صادقانهٔ مسیر، نه مبلغ صفر. */
    data class NoAmountFound(
        val engine: ReadingEngine,
        val detailFa: String,
        val rawText: String = "",
        /**
         * R2.3 — the obstacle sentence as DATA, so the UI never has to guess it back out of
         * [detailFa]. Only the [parseModelJson] obstacle branch sets it: the offline engine, the
         * local "no amount" miss and the MainViewModel crash branch all leave it null, so a crash
         * can no longer be rendered as "your photo is blurry". Additive and defaulted — every
         * existing call site keeps compiling untouched.
         */
        val environmentalObstacleFa: String? = null,
    ) : VisionScanResult()
}

/**
 * بدنهٔ JSON پاسخ مدل (SPEC.md §2.1 بند ۳). `amount_rial` عمداً [JsonElement] است: مدل عدد را گاه
 * `1500000`، گاه `"۱,۵۰۰,۰۰۰ ریال"` و گاه `"1500000.0"` می‌نویسد و هیچ‌کدام نباید پیش از
 * اعتبارسنجی به Double تبدیل شود. سه کلیدِ واحد و برچسبِ مبلغ بیرون از سندند و فقط خوانده می‌شوند؛
 * پرامپت آن‌ها را نمی‌خواهد، پس نبودشان حالتِ عادی است و چیزی را اثبات نمی‌کند.
 */
data class GeminiReceiptPayload(
    @SerializedName("raw_text") val rawText: String? = null,
    @SerializedName("amount_rial") val amountRial: JsonElement? = null,
    @SerializedName("store_name") val storeName: String? = null,
    @SerializedName("tracking_code") val trackingCode: String? = null,
    @SerializedName("date_time") val dateTime: String? = null,
    @SerializedName("environmental_obstacle") val environmentalObstacle: String? = null,
    @SerializedName("amount_unit") val amountUnit: String? = null,
    @SerializedName("unit") val unit: String? = null,
    @SerializedName("currency") val currency: String? = null,
    @SerializedName("amount_label") val amountLabel: String? = null,
)
