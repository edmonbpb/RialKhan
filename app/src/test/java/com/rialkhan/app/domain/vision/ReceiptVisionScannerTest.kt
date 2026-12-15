package com.rialkhan.app.domain.vision

import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiProbeVerdict
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.data.network.probeFailureLabelFa
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.offline.AiMode
import com.rialkhan.app.domain.offline.AiModeResolver
import com.rialkhan.app.domain.offline.GatewayAvailability
import com.rialkhan.app.domain.offline.ScanEnginePreference
import com.rialkhan.app.domain.offline.VisionTextGateway
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests of the receipt vision engine (TEST_PLAN.md 2, SPEC.md 2.1).
 *
 * Only the pure parts are covered: JSON fencing, parsing, amount validation, the
 * un-formattable answer branch and the per-reason wording. There is no network, no
 * Bitmap and no Mockito here, which is what lets these run on a bare JVM.
 */
class ReceiptVisionScannerTest {

    private val specShapedJson = """
        {
          "raw_text": "سوپرمارکت باران\nتاریخ: ۱۴۰۳/۰۷/۱۲\nمبلغ قابل پرداخت: ۱,۵۰۰,۰۰۰ ریال",
          "amount_rial": 1500000,
          "store_name": "سوپرمارکت باران",
          "tracking_code": "1234567890",
          "date_time": "۱۴۰۳/۰۷/۱۲ ۱۴:۳۰"
        }
    """.trimIndent()

    // ---- ۱: قفس‌زدنِ محتاطانهٔ JSON ------------------------------------------------------------

    @Test
    fun removesTheJsonFenceTheModelInsistedOnAdding() {
        val fenced = "```json\n$specShapedJson\n```"
        assertEquals(ReceiptVisionScanner.stripJsonFences(fenced), ReceiptVisionScanner.stripJsonFences(specShapedJson))
    }

    @Test
    fun removesBareFencesAndAnIntroductorySentenceToo() {
        val noisy = "پاسخ رسید:\n```\n$specShapedJson\n```\nموفق باشید"
        val cleaned = ReceiptVisionScanner.stripJsonFences(noisy)
        assertTrue(cleaned.startsWith("{"))
        assertTrue(cleaned.endsWith("}"))
        assertFalse(cleaned.contains("```"))
        assertFalse(cleaned.contains("موفق باشید"))
    }

    @Test
    fun leavesAPlainObjectExactlyAsItIs() {
        assertEquals(specShapedJson.trim(), ReceiptVisionScanner.stripJsonFences(specShapedJson))
    }

    @Test
    fun aFencedResponseStillParsesToTheOneDecisiveAmount() {
        val result = ReceiptVisionScanner.parseModelJson("```json\n$specShapedJson\n```")
        val reading = assertRecognised(result)
        assertEquals(1500000L, reading.amountRial)
    }

    // ---- ۲: پارسِ خوش‌ساخت و تک‌مبلغی (SPEC §2.1 بند ۳ و ۴) ----------------------------------

    @Test
    fun parsesTheDocumentedShapeIntoOneDecisiveReading() {
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(specShapedJson))
        assertEquals(1500000L, reading.amountRial)
        assertEquals(ReadingEngine.GeminiVision, reading.engine)
        assertEquals("سوپرمارکت باران", reading.storeName)
        assertEquals("1234567890", reading.trackingCode)
        assertEquals("۱۴۰۳/۰۷/۱۲ ۱۴:۳۰", reading.dateTime)
        assertTrue(reading.rawText.contains("مبلغ قابل پرداخت"))
        assertTrue("متن خام خط‌به‌خط می‌ماند", reading.rawText.lines().size >= 3)
        assertEquals("بینایی ماشین هیچ کاندیدای مبهمی تحویل نمی‌دهد", 0, reading.alternativeNumberCount)
        assertEquals(emptyList<String>(), reading.limitationsFa)
    }

    @Test
    fun acceptsAnAmountTheModelWroteAsAPersianGroupedString() {
        val json = """{"raw_text":"فروشگاه 1500000","amount_rial":"۱,۵۰۰,۰۰۰ ریال"}"""
        assertEquals(1500000L, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).amountRial)
    }

    @Test
    fun acceptsAnAmountWrittenWithATrailingDecimalPoint() {
        val json = """{"raw_text":"فروشگاه 1500000","amount_rial":"1500000.0"}"""
        assertEquals(1500000L, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).amountRial)
    }

    @Test
    fun unknownOptionalFieldsAreIgnoredInsteadOfBreakingTheParse() {
        val json = """
            {"raw_text":"فروشگاه 250000","amount_rial":250000,"confidence":"high","items":["a","b"]}
        """.trimIndent()
        assertEquals(250000L, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).amountRial)
    }

    // ---- ۳: رد کردن مبلغ‌های بی‌اعتبار، نه تبدیل آن‌ها به صفر --------------------------------

    @Test
    fun rejectsANegativeAmount() {
        val json = """{"raw_text":"فروشگاه","amount_rial":-1500000}"""
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    @Test
    fun rejectsAZeroAmountInsteadOfReportingItAsAFreeReceipt() {
        val json = """{"raw_text":"فروشگاه","amount_rial":0}"""
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    @Test
    fun rejectsAMissingAmountKeyEvenWhenTheTextLooksPerfect() {
        val json = """{"raw_text":"سوپرمارکت باران\nمبلغ نامشخص"}"""
        val malformed = assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
        assertTrue(malformed.problemFa.orEmpty().contains("amount_rial"))
    }

    @Test
    fun rejectsAnAmountThatIsNotNumberOrTextAtAll() {
        val json = """{"raw_text":"فروشگاه","amount_rial":{"rial":1500000}}"""
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    @Test
    fun rejectsACardNumberSmuggledInTheAmountField() {
        val json = """{"raw_text":"کارت: 6037-9918-1234-5678","amount_rial":6037991812345678}"""
        val malformed = assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
        assertTrue(
            "سقف واقع‌گرایی باید شماره ۱۶ رقمی را بگیرد",
            malformed.problemFa.orEmpty().contains(
                PersianNumberUtil.toPersianAmount(ReceiptVisionScanner.MAX_ACCEPTED_RIAL),
            ),
        )
    }

    @Test
    fun rejectsAnAbsurdlyLargeAmountBeyondTheMoneyRange() {
        val json = """{"raw_text":"فروشگاه","amount_rial":999999999999999999}"""
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    @Test
    fun keepsTheLargestAmountTheRangeStillAllows() {
        val json = """{"raw_text":"اسناد کلان تجاری ${ReceiptVisionScanner.MAX_ACCEPTED_RIAL}","amount_rial":${ReceiptVisionScanner.MAX_ACCEPTED_RIAL}}"""
        assertEquals(
            ReceiptVisionScanner.MAX_ACCEPTED_RIAL,
            assertRecognised(ReceiptVisionScanner.parseModelJson(json)).amountRial,
        )
    }

    // ---- ۴: متن خامِ خالی، خوانش موفق نیست ---------------------------------------------------

    @Test
    fun rejectsAnEmptyRawTextThatClaimsASuccessfulRead() {
        val json = """{"raw_text":"","amount_rial":1500000,"store_name":"سوپرمارکت باران"}"""
        val malformed = assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
        assertTrue(malformed.problemFa.orEmpty().contains("raw_text"))
    }

    @Test
    fun rejectsARawTextThatIsOnlyWhitespace() {
        val json = """{"raw_text":"   \n  ","amount_rial":1500000}"""
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    // ---- ۵: مدل بی‌قالب = MalformedModelOutput، با متن خام قابل بازیابی -----------------------

    @Test
    fun keepsTheRawModelTextWhenItAnsweredWithHtmlInsteadOfJson() {
        val garbage = "<html><body>خطای ۵۰۳</body></html>"
        val malformed = assertMalformed(ReceiptVisionScanner.parseModelJson(garbage), garbage)
        assertEquals("متن خام باید عیناً برای عیب‌یابی بماند", garbage, malformed.raw)
    }

    @Test
    fun rejectsAnEmptyModelResponseWithoutInventingAnAmount() {
        assertMalformed(ReceiptVisionScanner.parseModelJson(""), "")
        assertMalformed(ReceiptVisionScanner.parseModelJson("null"), "null")
        assertMalformed(ReceiptVisionScanner.parseModelJson("{}"), "{}")
    }

    // ---- ۶: واحدِ مبلغ سه حالت دارد؛ نبودِ شاهد هرگز «ریال» نیست -----------------------------
    //
    // T-2/T-4. پرامپت عمداً به مدل گفته در شک کلیدِ واحد را ننویسد، پس «کلید نبود» یعنی «مدل
    // نگفت». واحد از خودِ raw_text (و از برچسبِ مبلغ، اگر پاسخ مدل یکی داشت) گرفته می‌شود و اگر
    // شواهد نبود یا دو شاهد یکی نبودند، خوانش «نامشخص» می‌ماند. واحدِ غلط دقیقاً یک خطای
    // ده‌برابری است که با اطمینان خوانده می‌شود.

    @Test
    fun exposesTheTomanUnitAndNeverDividesTheAmount() {
        val json = """{"raw_text":"قیمت: ۱۵۰,۰۰۰ تومان","amount_rial":150000,"amount_unit":"تومان"}"""
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals("همان عدد خام مدل، بدون تقسیم", 150000L, reading.amountRial)
        assertEquals("تومان", reading.reportedUnitFa)
        assertEquals(AmountUnit.Toman, reading.reportedUnit)
        assertTrue(reading.amountMayBeToman)
    }

    @Test
    fun treatsTheTomanWordInsideTheAmountFieldAsAUnitClaim() {
        val json = """{"raw_text":"جمع: ۱۵۰,۰۰۰","amount_rial":"۱۵۰,۰۰۰ تومان"}"""
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(150000L, reading.amountRial)
        assertTrue(reading.amountMayBeToman)
    }

    /**
     * جایگزینِ آزمونِ قدیمیِ `defaultsToRialWhenTheModelNamedNoUnit`.
     *
     * آن آزمون «ریال» را از *نبودِ* یک کلید می‌گرفت و همان را درست اعلام می‌کرد. این سندِ همان
     * ورودی است و نتیجه فقط به یک دلیل عوض می‌شود: `raw_text` واقعاً «ریال» را چاپ کرده، پس ریال
     * اینجا یک شاهد دارد و دیگر پیش‌فرضِ بی‌شاهد نیست.
     */
    @Test
    fun namesRialOnlyBecauseTheReceiptTextActuallyPrintsRial() {
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(specShapedJson))
        assertEquals("ریال", reading.reportedUnitFa)
        assertEquals(AmountUnit.Rial, reading.reportedUnit)
        assertFalse(reading.amountMayBeToman)
        assertFalse(reading.unitIsUnknown)
        assertTrue("شاهدِ ریال در raw_text است، نه نبودِ کلیدِ واحد", reading.rawText.contains("ریال"))
    }

    /** رسیدِ تومان‌نوشته با هیچ کلیدِ واحدی: واحد از متنِ رسید خوانده می‌شود. */
    @Test
    fun readsTomanFromTheReceiptTextWhenTheModelNamedNoUnit() {
        val json = """{"raw_text":"سوپرمارکت باران\nمبلغ قابل پرداخت: ۱۵۰,۰۰۰ تومان","amount_rial":150000}"""
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals("تومان خوانده می‌شود، نه ریالِ ده‌برابر کوچک‌تر", "تومان", reading.reportedUnitFa)
        assertEquals(AmountUnit.Toman, reading.reportedUnit)
        assertTrue(reading.amountMayBeToman)
        assertEquals("عدد دست‌نخورده می‌ماند", 150000L, reading.amountRial)
    }

    /** برچسبِ لاتینِ «Toman» روی رسید هم همان تومان است. */
    @Test
    fun readsLatinTomanLabelFromTheReceiptText() {
        val json = """{"raw_text":"Store 7\nTotal: 150,000 Toman","amount_rial":150000}"""
        assertEquals(AmountUnit.Toman, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).reportedUnit)
    }

    /** هیچ‌جا واژهٔ واحد نبود: «نامشخص»، و نه «ریال». */
    @Test
    fun leavesTheUnitUnknownWhenNothingNamesIt() {
        val json = """{"raw_text":"سوپرمارکت باران\nمبلغ قابل پرداخت: ۱۵۰,۰۰۰","amount_rial":150000}"""
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(
            "نبودِ شاهد، ریال بودن نیست",
            ReceiptVisionScanner.UNKNOWN_UNIT_FA,
            reading.reportedUnitFa,
        )
        assertEquals(AmountUnit.Unknown, reading.reportedUnit)
        assertTrue(reading.unitIsUnknown)
        assertFalse("نامشخص هیچ چیزی را ادعا نمی‌کند", reading.amountMayBeToman)
    }

    /** واژهٔ هم‌خطِ رقم بر واژهٔ دورِ سرِ رسید می‌چربد. */
    @Test
    fun prefersTheUnitNearestTheAmountOverADistantOne() {
        val json = """{"raw_text":"قیمت‌ها به ریال است\nتاریخ: ۱۴۰۳/۰۷/۱۲\nمبلغ: ۱۵۰,۰۰۰ تومان","amount_rial":150000}"""
        assertEquals(AmountUnit.Toman, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).reportedUnit)
    }

    /** دو واژه در دو خطِ هم‌فاصله از رقم: تساوی، حدس نیست. */
    @Test
    fun reportsUnknownWhenTwoUnitsSitAtTheSameDistance() {
        val json = """{"raw_text":"ریال\nمبلغ: ۱۵۰,۰۰۰\nتومان","amount_rial":150000}"""
        assertEquals(AmountUnit.Unknown, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).reportedUnit)
    }

    /** کلیدِ واحد و رشتهٔ مبلغ مخالف هم‌اند: دو شاهدِ مخالف، شاهد نیست. */
    @Test
    fun reportsUnknownWhenTheUnitKeyAndTheAmountStringDisagree() {
        val json = """{"raw_text":"مبلغ: ۱۵۰,۰۰۰","amount_rial":"۱۵۰,۰۰۰ تومان","amount_unit":"ریال"}"""
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(AmountUnit.Unknown, reading.reportedUnit)
        assertEquals(ReceiptVisionScanner.UNKNOWN_UNIT_FA, reading.reportedUnitFa)
        assertFalse(reading.amountMayBeToman)
    }

    /** برچسبِ مبلغ، اگر پاسخ مدل یکی را داوطلبانه بفرستد، کنارِ خودِ رقم حساب می‌شود. */
    @Test
    fun usesTheAmountLabelTheModelVolunteersAsUnitEvidence() {
        val json = """{"raw_text":"مبلغ: 150,000","amount_rial":150000,"amount_label":"مبلغ قابل پرداخت (تومان)"}"""
        assertEquals(AmountUnit.Toman, assertRecognised(ReceiptVisionScanner.parseModelJson(json)).reportedUnit)
    }

    /**
     * تابعِ خالصِ تصمیم، مستقیم. هیچ‌کدام از این شاخه‌ها نیاز به مدل یا شبکه ندارند و همان درختِ
     * واقعیِ تصمیم‌اند.
     */
    @Test
    fun decideAmountUnitFollowsTheDocumentedOrder() {
        val rialWord = "ریال"
        val tomanWord = "تومان"

        assertEquals(AmountUnit.Toman, ReceiptVisionScanner.decideAmountUnit(tomanWord, "150000", "x"))
        assertEquals(AmountUnit.Rial, ReceiptVisionScanner.decideAmountUnit(rialWord, "150000", "x"))
        assertEquals(AmountUnit.Toman, ReceiptVisionScanner.decideAmountUnit("TMN", "150000", "x"))
        assertEquals("کلیدِ بی‌واژه چیزی نمی‌گوید", AmountUnit.Unknown, ReceiptVisionScanner.decideAmountUnit("IRT", "150000", "فروشگاه"))
        assertEquals(
            "تعارضِ کلید و مبلغ",
            AmountUnit.Unknown,
            ReceiptVisionScanner.decideAmountUnit(rialWord, "150,000 $tomanWord", "فروشگاه"),
        )
        assertEquals(
            "کلیدی که هر دو واژه را دارد واحد را تعیین نمی‌کند",
            AmountUnit.Unknown,
            ReceiptVisionScanner.decideAmountUnit(
                "$rialWord یا $tomanWord",
                "150000",
                "فروشگاه",
                amountDigits = "150000",
            ),
        )
        assertEquals(
            "واژهٔ تنها در متنِ رسید",
            AmountUnit.Toman,
            ReceiptVisionScanner.decideAmountUnit(null, "150000", "مبلغ: 150,000 $tomanWord"),
        )
        assertEquals(
            "هیچ واژه‌ای در هیچ‌جا",
            AmountUnit.Unknown,
            ReceiptVisionScanner.decideAmountUnit(null, "150000", "مبلغ: 150,000"),
        )
        assertEquals(
            "رقمِ بازنویسی‌شده: واژهٔ تنها در متن هم خوانده می‌شود",
            AmountUnit.Rial,
            ReceiptVisionScanner.decideAmountUnit(null, "150000000", "همان مبلغ به $rialWord"),
        )
    }

    /** پلِ سازگاری: خوانشِ قدیمیِ بدونِ واحد، نامشخص است و نه ریال. */
    @Test
    fun legacyReadingWithoutAnyUnitFieldsIsUnknown() {
        val legacy = ReceiptReading(
            amountRial = 150_000L,
            rawText = "رسید",
            storeName = null,
            trackingCode = null,
            dateTime = null,
            engine = ReadingEngine.GeminiVision,
            modelUsed = "gemini-test",
            usageTokens = 0,
            reportedUnitFa = null,
            amountMayBeToman = false,
            limitationsFa = emptyList(),
            alternativeNumberCount = 0,
        )
        assertEquals(AmountUnit.Unknown, legacy.reportedUnit)
        assertTrue(legacy.unitIsUnknown)
    }

    // ---- ۷: خطای بالادستی هرگز به مبلغ بدل نمی‌شود -------------------------------------------

    @Test
    fun aSanctionBlockedUpstreamResultIsVisionUnavailableAndNotAFakeAmount() {
        val sanction = GeminiResult.Error(
            errorMessage = "تحریم جغرافیایی گوگل (کد 403): User location is not supported. " +
                "مدل‌های آزموده‌شده: ${GeminiClient.DEFAULT_MODEL}",
            isSanctionBlocked = true,
        )
        val reason = ReceiptVisionScanner.classifyVisionFailure(sanction.errorMessage, sanction.isSanctionBlocked)
        assertEquals(VisionUnavailableReason.SanctionBlocked, reason)

        // همان پیام اگر به‌عنوان متن مدل وارد پارس شود هم هیچ مبلغی نمی‌سازد.
        assertMalformed(ReceiptVisionScanner.parseModelJson(sanction.errorMessage), sanction.errorMessage)
    }

    @Test
    fun aSanctionFlagSurvivesEvenWhenTheWordingLooksLikeATransportError() {
        val message = "${probeFailureLabelFa(GeminiProbeVerdict.ConnectionFailed)} — مدل‌های آزموده‌شده: gemini-2.5-flash"
        assertEquals(VisionUnavailableReason.SanctionBlocked, ReceiptVisionScanner.classifyVisionFailure(message, true))
    }

    @Test
    fun transportFailuresStillMapToNoConnectivity() {
        for (verdict in listOf(
            GeminiProbeVerdict.TimedOut,
            GeminiProbeVerdict.ConnectionFailed,
            GeminiProbeVerdict.TlsFailed,
            GeminiProbeVerdict.TransportError,
        )) {
            val message = "${probeFailureLabelFa(verdict)} (java.net.SocketTimeoutException) — مدل‌ها"
            assertEquals(
                "خطای $verdict باید نبودِ اتصال باشد",
                VisionUnavailableReason.NoConnectivity,
                ReceiptVisionScanner.classifyVisionFailure(message, false),
            )
        }
    }

    /** The fix must not turn into a blanket silence: a genuine route failure still says so. */
    @Test
    fun aTrueConnectivityVerdictStillMapsToNoConnectivity() {
        for (verdict in listOf(
            GeminiProbeVerdict.TimedOut,
            GeminiProbeVerdict.ConnectionFailed,
        )) {
            val message = probeFailureLabelFa(verdict) + " (java.net.SocketTimeoutException)"
            assertEquals(
                "verdict $verdict is a route failure and stays on the route sentence",
                VisionUnavailableReason.NoConnectivity,
                ReceiptVisionScanner.classifyVisionFailure(message, false),
            )
        }
    }

    /** Priority is untouched: the sanction flag and a Google 5xx still outrank any wording. */
    @Test
    fun sanctionAndServerStatusStillOutrankTheWording() {
        val message = probeFailureLabelFa(GeminiProbeVerdict.TransportError) +
            " (java.net.SocketTimeoutException)"
        assertEquals(
            VisionUnavailableReason.SanctionBlocked,
            ReceiptVisionScanner.classifyVisionFailure(message, true),
        )
        assertEquals(
            VisionUnavailableReason.ServerUnavailable,
            ReceiptVisionScanner.classifyVisionFailure(message, false, httpCode = 503),
        )
    }

    @Test
    fun aRefusalOrASilentModelIsRequestRejectedAndNeverAnAmount() {
        assertEquals(
            VisionUnavailableReason.RequestRejected,
            ReceiptVisionScanner.classifyVisionFailure("گوگل کد 429 پس داد: quota exceeded", false),
        )
        assertEquals(
            VisionUnavailableReason.RequestRejected,
            ReceiptVisionScanner.classifyVisionFailure("مدل بدون هیچ متن پاسخ داد (finishReason=MAX_TOKENS)", false),
        )
        assertEquals(
            VisionUnavailableReason.RequestRejected,
            ReceiptVisionScanner.classifyVisionFailure(null, false),
        )
    }

    @Test
    fun everyUnavailableReasonHasItsOwnHonestPersianMessage() {
        val messages = VisionUnavailableReason.entries.map { reason ->
            val text = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA[reason]
            assertTrue("دلیل ${reason.name} بدون پیام نماند", !text.isNullOrBlank())
            text!!
        }
        assertEquals(messages.size, messages.distinct().size)
    }

    // ---- ۹: پرامپت، قرارداد SPEC §2.1 بند ۲ و ۳ را می‌برد ------------------------------------

    @Test
    fun promptAsksForExactlyTheDocumentedJsonObject() {
        val prompt = ReceiptVisionScanner.RECEIPT_VISION_PROMPT_FA
        listOf("raw_text", "amount_rial", "store_name", "tracking_code", "date_time").forEach { key ->
            assertTrue("پرامپت باید کلید $key را بخواهد", prompt.contains(key))
        }
        assertTrue(prompt.contains("فقط و فقط یک شیء JSON"))
    }

    @Test
    fun promptForbidsTheDecoyNumbersAndDemandsPlainJson() {
        val prompt = ReceiptVisionScanner.RECEIPT_VISION_PROMPT_FA
        listOf("کارت ۱۶ رقمی", "پیگیری", "ترمینال", "تاریخ", "موجودی", "Balance", "قابل پرداخت").forEach { word ->
            assertTrue("پرامپت باید $word را از مبلغ منع کند", prompt.contains(word))
        }
        assertTrue("درخواستِ بدون قفس کد", prompt.contains("قفس کد"))
        assertTrue("تک‌مبلغی مقتدر", prompt.contains("مقتدرانه"))
        assertFalse("پرامپت هیچ کاندیدای مبهمی به مدل پیشنهاد نمی‌دهد", prompt.contains("candidates"))
    }

    @Test
    fun promptForbidsUnitConversionInsideTheModel() {
        assertTrue(ReceiptVisionScanner.RECEIPT_VISION_PROMPT_FA.contains("تقسیم هم نکن"))
    }

    @Test
    fun visionImageCapFollowsSpecTwoPointOne() {
        assertEquals(1200, ReceiptVisionScanner.VISION_MAX_EDGE)
    }

    // ---- helpers ---------------------------------------------------------------------------

    // ================================================================
    // T-30 — which bucket a real Google answer falls into, measured on the SM-A155F.
    // Persians are written as escapes here on purpose: this file's fixtures are Latin so a mangled
    // codepoint cannot quietly change what the assertion claims.
    // ================================================================
    @Test
    fun aServerSideOverloadIsNotReportedAsARefusalOfTheRequest() {
        // What Google actually answered on 2026-10-05 for the camera shot. The screen used to call
        // this "Google refused the request", blaming the key for Google's own capacity.
        val reason = ReceiptVisionScanner.classifyVisionFailure(
            messageFa = "503: This model is currently experiencing high demand. " +
                "Spikes in demand are usually temporary. Please try again later.",
            isSanctionBlocked = false,
            httpCode = 503,
        )
        assertEquals(VisionUnavailableReason.ServerUnavailable, reason)
        assertNotEquals(VisionUnavailableReason.RequestRejected, reason)
    }

    @Test
    fun aTimeoutWithNoStatusAtAllIsStillARouteProblem() {
        val reason = ReceiptVisionScanner.classifyVisionFailure(
            messageFa = probeFailureLabelFa(GeminiProbeVerdict.TimedOut) + " (timeout)",
            isSanctionBlocked = false,
            httpCode = null,
        )
        assertEquals(VisionUnavailableReason.NoConnectivity, reason)
    }

    @Test
    fun aRefusalFromTheApiLayerDoesNotBecomeTheServerBucket() {
        val reason = ReceiptVisionScanner.classifyVisionFailure(
            messageFa = "an edge page that is not the Gemini API's own JSON",
            isSanctionBlocked = false,
            httpCode = 403,
        )
        assertEquals(VisionUnavailableReason.RequestRejected, reason)
    }

    // ---- ۱۰: موانع محیطی و بازبینی کلامی هوش مصنوعی ----------------------------------------

    @Test
    fun returnsNoAmountFoundWhenEnvironmentalObstaclePresentAndAmountIsNull() {
        val obstacleText = "عکس بسیار تار است"
        val json = """
            {
              "raw_text": "رسید تار و ناخوانا",
              "amount_rial": null,
              "environmental_obstacle": "$obstacleText"
            }
        """.trimIndent()

        val result = ReceiptVisionScanner.parseModelJson(json)
        assertTrue("باید NoAmountFound برگردد ولی $result شد", result is VisionScanResult.NoAmountFound)
        val noAmount = result as VisionScanResult.NoAmountFound
        assertEquals(ReadingEngine.GeminiVision, noAmount.engine)
        assertEquals(obstacleText, noAmount.detailFa)
        assertEquals("رسید تار و ناخوانا", noAmount.rawText)
        // R2.3 — the same sentence must also travel as DATA: the UI picks its low-quality card from
        // this field, never by guessing the reason back out of detailFa (a crash fills detailFa with
        // an exception message and stays null here).
        assertEquals(obstacleText, noAmount.environmentalObstacleFa)
    }

    @Test
    fun recognisesAmountAndPopulatesEnvironmentalObstacleWhenObstacleNotedWithValidAmount() {
        val obstacleText = "نور شدید"
        val json = """
            {
              "raw_text": "سوپرمارکت باران\nمبلغ: ۱,۵۰۰,۰۰۰ ریال",
              "amount_rial": 1500000,
              "environmental_obstacle": "$obstacleText"
            }
        """.trimIndent()

        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(1500000L, reading.amountRial)
        assertEquals(obstacleText, reading.environmentalObstacle)
        assertTrue(
            "تذکر مانع محیطی باید به limitationsFa افزوده شود",
            reading.limitationsFa.any { it.contains("تذکر هوش مصنوعی دربارهٔ تصویر: $obstacleText") },
        )
    }

    @Test
    fun recognisesAmountWhenTranscriptionCarriesVerbalWordsWitness() {
        // فیش بدون رقم صریح ۵۰۰۰۰۰ در متن، اما با حروف «پانصد هزار ریال»
        // R2.1 moved the words arm inside the per-line loop and made the line price it. This test's
        // round-1 fixture spelled the amount as Toman words while the claim put the same digits up
        // as a Rial figure - the ten-times mirror the re-priced arm must refuse - so the fixture
        // moved to the Rial-line spelling the arm still honours, keeping every assertion but unit.
        val json = """
            {
              "raw_text": "فروشگاه نمونه\nمبلغ پرداختی: پانصد هزار ریال تمام\nشماره پیگیری: ۹۸۷۶۵",
              "amount_rial": 500000,
              "amount_unit": "ریال"
            }
        """.trimIndent()

        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(500000L, reading.amountRial)
        assertEquals(AmountUnit.Rial, reading.reportedUnit)
    }

    @Test
    fun recognisesRialAmountWhenTranscriptionCarriesTomanVerbalWordsWitness() {
        // فیش ۵ میلیون ریال با حروف «پانصد هزار تومان» روی رسید
        val json = """
            {
              "raw_text": "شرکت خدماتی\nمبلغ به حروف: پانصد هزار تومان\nشناسه: ۱۱۱",
              "amount_rial": 5000000
            }
        """.trimIndent()

        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(5000000L, reading.amountRial)
    }

    // ---- ۱۰-ب: R2.1/R2.3 — the words arm priced per line, the obstacle carried as data ------

    @Test
    fun refusesTenTimesErrorCertifiedByVerbalWordsOnARialLine() {
        // R2.5 item 1, the contract's measured case: the paper spells پنجاه هزار ریال (50,000 Rial)
        // and the claim is 500,000. Round 1 searched the WHOLE rawText with a plain contains and
        // asked no currency word, so words(500000 / 10) = پنجاه هزار certified the tenth from the
        // Rial line itself — register row B-11 / B-75 F-01 arriving through the words door. The
        // Toman arm now wants a line that names Toman and never Rial; this line names only Rial,
        // and the digit rules were refusing it all along.
        val json = """
            {
              "raw_text": "مبلغ قابل پرداخت: پنجاه هزار ریال",
              "amount_rial": 500000
            }
        """.trimIndent()

        val result = ReceiptVisionScanner.parseModelJson(json)
        val malformed = assertMalformed(result, json)
        assertEquals(ReceiptVisionScanner.amountNotInTranscriptionProblemFa(500000L), malformed.problemFa)
    }

    @Test
    fun refusesShortVerbalFigureInsideLongerSpelledOne() {
        // R2.5 item 2: words(500) = پانصد is one leading word of the longer spelled figure
        // پانصد هزار و دویست — the plain-substring hole, the same class B-72 closed for digits.
        // The line prices its figure in Toman, so the Rial arm refuses the word outright (the arm
        // wants a line that never names Toman) and the Toman arm's own spelling, پنجاه, is not on
        // the paper at all.
        val json = """
            {
              "raw_text": "مبلغ: پانصد هزار و دویست تومان",
              "amount_rial": 500
            }
        """.trimIndent()

        val result = ReceiptVisionScanner.parseModelJson(json)
        val malformed = assertMalformed(result, json)
        assertEquals(ReceiptVisionScanner.amountNotInTranscriptionProblemFa(500L), malformed.problemFa)
    }

    @Test
    fun recognisesSelfCorrectedAmountFromVerbalTomanLine() {
        // R2.5 item 3 — the case the words arm EXISTS for (prompt item 7's self-correction): the
        // paper spells پانصد هزار تومان, the model read the Rial figure of that same money, and
        // words(amount / 10) = پانصد هزار stands as one whole phrase on a line naming Toman and
        // never Rial. No digit of the claim is printed anywhere.
        val json = """
            {
              "raw_text": "مبلغ به حروف: پانصد هزار تومان",
              "amount_rial": 5000000
            }
        """.trimIndent()

        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(5000000L, reading.amountRial)
    }

    @Test
    fun recognisesRialAmountFromVerbalRialLine() {
        // R2.5 item 4 — the Rial arm on a Rial line: words(amount) itself, priced by the line's own
        // currency word, on a slip that prints no digits at all.
        val json = """
            {
              "raw_text": "مبلغ به حروف: پنجاه هزار ریال",
              "amount_rial": 50000
            }
        """.trimIndent()

        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(json))
        assertEquals(50000L, reading.amountRial)
    }

    @Test
    fun crashShapedNoAmountFoundCarriesNoEnvironmentalObstacleFact() {
        // R2.3 / R2.5 item 5 — the exact shape MainViewModel builds when any exception escapes the
        // pipeline. The obstacle fact is absent, because the field is left at its default, so the UI
        // can no longer render a crash as "your photo is blurry" by sniffing detailFa.
        val crash = VisionScanResult.NoAmountFound(
            engine = ReadingEngine.GeminiVision,
            detailFa = "بینایی ماشین اجرا نشد: java.lang.IllegalStateException",
        )
        assertNull(crash.environmentalObstacleFa)

        // A payload missing the amount and stating no obstacle is a shape error, not the obstacle
        // card either — the only producer of a non-null obstacle fact is the parseModelJson branch.
        val json = """
            {
              "raw_text": "عکس تار است و ارقام ناخوانا هستند",
              "amount_rial": null
            }
        """.trimIndent()
        assertMalformed(ReceiptVisionScanner.parseModelJson(json), json)
    }

    // ---- ۱۱: کلاسِ بازتابیِ شاهد دوم باید در قواعد R8 صریحاً نگه داشته شود -------------------

    /**
     * `SecondWitnessPayload` is private and nested inside the companion, and Gson builds it
     * reflectively in `parseSecondWitnessAmount`. A release build without an explicit keep rule would
     * rename or strip it and silently turn every second witness into "no witness". The keep rule is
     * read from disk with comment lines dropped, so a comment naming the class cannot satisfy it.
     */
    @Test
    fun secondWitnessPayloadIsExplicitlyKeptWithItsFieldsInTheR8Rules() {
        val rules = uncommentedProguardRules()
        val payloadClass =
            "com.rialkhan.app.domain.vision.ReceiptVisionScanner\$Companion\$SecondWitnessPayload"

        val keepsClassAndMembers = Regex(
            """-keep\s+class\s+${Regex.escape(payloadClass)}\s*\{\s*\*;\s*}""",
        )
        val keepsFields = Regex(
            """-keepclassmembers\s+class\s+${Regex.escape(payloadClass)}\s*\{\s*<fields>;\s*}""",
        )

        assertTrue(
            "proguard-rules.pro must explicitly keep $payloadClass for Gson",
            keepsClassAndMembers.containsMatchIn(rules),
        )
        assertTrue(
            "proguard-rules.pro must keep the fields of $payloadClass for Gson",
            keepsFields.containsMatchIn(rules),
        )
    }

    private fun uncommentedProguardRules(): String {
        val fromModule = File("proguard-rules.pro")
        val fromRoot = File("app/proguard-rules.pro")
        val file = when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no proguard-rules.pro under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
        return file.readText().lineSequence()
            .map { it.trim() }
            .filterNot { it.isEmpty() || it.startsWith("#") }
            .joinToString("\n")
    }

    // ---- ۱۲: درگاه مشترک بینایی/متنی و مسیر آفلاین -----------------------------------------

    @Test
    fun offlineGatewayReadsWithBlankApiKeyAndAsksBothWitnessesOnTheSameImage() = runBlocking {
        val scanner = scannerWithFakeCloud()
        val gateway = RecordingVisionGateway(
            answers = listOf(
                GeminiResult.Success(text = specShapedJson, modelUsed = "gemma-offline"),
                GeminiResult.Success(text = """{"amount":1500000}"""),
            ),
        )

        val result = scanner.scanEncoded(
            apiKey = "",
            imageBase64 = "encoded-image",
            gateway = gateway,
        )

        val reading = assertRecognised(result)
        assertEquals(ReadingEngine.OfflineGemma, reading.engine)
        assertEquals("gemma-offline", reading.modelUsed)
        assertEquals(1500000L, reading.amountRial)
        assertEquals(WitnessState.Dual, reading.witnessState)
        assertEquals(2, gateway.calls.size)
        assertEquals(ReceiptVisionScanner.RECEIPT_VISION_PROMPT_FA, gateway.calls[0].prompt)
        assertEquals(ReceiptVisionScanner.SECOND_WITNESS_PROMPT_FA, gateway.calls[1].prompt)
        assertTrue(gateway.calls.all { it.imageBase64 == "encoded-image" })
        assertTrue(gateway.calls.all { it.imageMimeType == "image/jpeg" })
    }

    @Test
    fun offlineGatewayDisagreeingWitnessesLeaveTheReadingUncertain() = runBlocking {
        val scanner = scannerWithFakeCloud()
        val gateway = RecordingVisionGateway(
            answers = listOf(
                GeminiResult.Success(text = specShapedJson),
                GeminiResult.Success(text = """{"amount":15000000}"""),
            ),
        )

        val reading = assertRecognised(
            scanner.scanEncoded(apiKey = "", imageBase64 = "encoded-image", gateway = gateway),
        )

        assertEquals(ReadingEngine.OfflineGemma, reading.engine)
        assertEquals(WitnessState.DualDisagree, reading.witnessState)
    }

    @Test
    fun offlineGatewaySecondWitnessErrorKeepsSingleReadingWithSilentLimitation() = runBlocking {
        val scanner = scannerWithFakeCloud()
        val gateway = RecordingVisionGateway(
            answers = listOf(
                GeminiResult.Success(text = specShapedJson),
                GeminiResult.Error(errorMessage = "second witness failed"),
            ),
        )

        val reading = assertRecognised(
            scanner.scanEncoded(apiKey = "", imageBase64 = "encoded-image", gateway = gateway),
        )

        assertEquals(WitnessState.Single, reading.witnessState)
        assertTrue(reading.limitationsFa.contains(ReceiptVisionScanner.SECOND_WITNESS_SILENT_LIMITATION_FA))
    }

    @Test
    fun offlineGatewayPreflightUnavailableStopsBeforeAnyModelCall() = runBlocking {
        val scanner = scannerWithFakeCloud()
        val gateway = RecordingVisionGateway(
            availability = GatewayAvailability(
                reason = VisionUnavailableReason.OfflineModelMissing,
                detailFa = "model file is not installed",
            ),
            answers = listOf(GeminiResult.Success(text = specShapedJson)),
        )

        val result = scanner.scanEncoded(apiKey = "", imageBase64 = "encoded-image", gateway = gateway)

        val unavailable = result as VisionScanResult.VisionUnavailable
        assertEquals(VisionUnavailableReason.OfflineModelMissing, unavailable.reason)
        assertEquals("model file is not installed", unavailable.detailFa)
        assertTrue("preflight must stop before any model call", gateway.calls.isEmpty())
    }

    @Test
    fun offlineGatewayErrorReportsOfflineRuntimeError() = runBlocking {
        val scanner = scannerWithFakeCloud()
        val gateway = RecordingVisionGateway(
            answers = listOf(GeminiResult.Error(errorMessage = "local runtime failed")),
        )

        val result = scanner.scanEncoded(apiKey = "", imageBase64 = "encoded-image", gateway = gateway)

        val unavailable = result as VisionScanResult.VisionUnavailable
        assertEquals(VisionUnavailableReason.OfflineRuntimeError, unavailable.reason)
        assertEquals("local runtime failed", unavailable.detailFa)
    }

    @Test
    fun aiModeResolverHonoursExplicitPreferencesAndAutoBoundaries() {
        for (installed in listOf(false, true)) {
            for (hasKey in listOf(false, true)) {
                for (online in listOf(false, true)) {
                    assertEquals(
                        AiMode.OfflineGemma,
                        AiModeResolver.resolve(ScanEnginePreference.OfflineGemma, installed, hasKey, online),
                    )
                    assertEquals(
                        AiMode.OnlineGemini,
                        AiModeResolver.resolve(ScanEnginePreference.OnlineGemini, installed, hasKey, online),
                    )
                    val expectedAuto = if (installed && (!hasKey || !online)) {
                        AiMode.OfflineGemma
                    } else {
                        AiMode.OnlineGemini
                    }
                    assertEquals(
                        "auto($installed, $hasKey, $online)",
                        expectedAuto,
                        AiModeResolver.resolve(ScanEnginePreference.Auto, installed, hasKey, online),
                    )
                }
            }
        }
    }

    @Test
    fun offlineEngineLabelIsNonBlankAndDistinctFromTheCloudOne() {
        val offline = ReadingEngine.OfflineGemma.labelFa
        assertTrue(offline.isNotBlank())
        assertTrue(ReadingEngine.GeminiVision.labelFa.isNotBlank())
        assertNotEquals(ReadingEngine.GeminiVision.labelFa, offline)
    }

    @Test
    fun parseModelJsonStillProducesGeminiVisionByDefault() {
        val reading = assertRecognised(ReceiptVisionScanner.parseModelJson(specShapedJson))
        assertEquals(ReadingEngine.GeminiVision, reading.engine)
    }

    private fun scannerWithFakeCloud(): ReceiptVisionScanner =
        ReceiptVisionScanner(GeminiClient(AppNetworkManager()))

    private class RecordingVisionGateway(
        override val engine: ReadingEngine = ReadingEngine.OfflineGemma,
        private val availability: GatewayAvailability? = null,
        private val answers: List<GeminiResult>,
    ) : VisionTextGateway {
        data class Call(
            val apiKey: String,
            val prompt: String,
            val imageBase64: String?,
            val imageMimeType: String,
            val model: String,
            val history: List<GeminiHistoryTurn>,
        )

        val calls = mutableListOf<Call>()
        private var next = 0

        override fun preflightUnavailable(): GatewayAvailability? = availability

        override suspend fun generateResponse(
            apiKey: String,
            prompt: String,
            imageBase64: String?,
            imageMimeType: String,
            model: String,
            history: List<GeminiHistoryTurn>,
        ): GeminiResult {
            calls += Call(apiKey, prompt, imageBase64, imageMimeType, model, history)
            val answer = answers.getOrElse(next) { answers.last() }
            next += 1
            return answer
        }
    }

    private fun assertRecognised(result: VisionScanResult): ReceiptReading {
        assertTrue("انتظار Recognised بود، دریافت: $result", result is VisionScanResult.Recognised)
        return (result as VisionScanResult.Recognised).reading
    }

    private fun assertMalformed(result: VisionScanResult, raw: String): VisionScanResult.MalformedModelOutput {
        assertTrue("انتظار MalformedModelOutput بود، دریافت: $result", result is VisionScanResult.MalformedModelOutput)
        val malformed = result as VisionScanResult.MalformedModelOutput
        assertEquals("متن خام مدل باید همان ورودی بماند", raw, malformed.raw)
        assertTrue("رد شدن باید دلیل داشته باشد", !malformed.problemFa.isNullOrBlank())
    // The owner ruled on 2026-10-18 that this app reads receipts from Google only: when that
    // answer is refused or malformed there is no second engine to fall back to, so the result
    // type must not grow a field that could hold a figure again. That is the rule now held here.
    assertTrue(
        "the rejected branch grew a fallback field again — receipts are read from the online model only",
        VisionScanResult.MalformedModelOutput::class.java.declaredFields
            .none { it.name.contains("allback", ignoreCase = true) },
    )
        return malformed
    }
}
