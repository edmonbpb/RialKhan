package com.rialkhan.app.domain.vision

import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.data.model.OcrResult
import com.rialkhan.app.data.network.AntiSanctionDns
import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiProbeVerdict
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.data.network.probeFailureLabelFa
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * آزمون‌های واحد موتور بینایی رسید (TEST_PLAN.md §2، SPEC.md §2.1).
 *
 * فقط بخش‌های خالص پوشش داده می‌شوند: قفس‌زدن JSON، پارس، اعتبارسنجی مبلغ، شاخهٔ پاسخ بی‌قالب و
 * برچسب فال‌بک محلی. هیچ شبکه، هیچ Bitmap و هیچ Mockito در کار نیست — همین‌ها روی JVM خالی می‌روند.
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

    /** فال‌بکِ محلی هم واحدِ بی‌شاهد را «نامشخص» می‌گوید، نه ریال. */
    @Test
    fun localEngineWithoutAUnitWordIsUnknownNotRial() {
        val bare = OcrCandidate(amount = 150_000L, formattedText = "150,000", confidence = 90)
        assertNull("کاندیدای بی‌واحد نباید واحدی ادعا کند", bare.currencyUnit)

        val reading = assertRecognised(
            ReceiptVisionScanner.localReadingFrom(OcrResult(primaryCandidate = bare, rawText = "فاکتور"))
        )
        assertEquals(ReceiptVisionScanner.UNKNOWN_UNIT_FA, reading.reportedUnitFa)
        assertEquals(AmountUnit.Unknown, reading.reportedUnit)
        assertTrue(reading.unitIsUnknown)
        assertFalse("هیچ ضربی بی‌صدا انجام نمی‌شود", reading.amountMayBeToman)
        assertEquals(150_000L, reading.amountRial)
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
        // B-45 -- DnsResolutionFailed is out of this list on purpose: a silent resolver now lands on
        // DnsBlocked instead, which is the section below. Everything still here is a route failure.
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

    // ---- B-45: a DNS-only failure stops accusing the internet --------------------------------
    //
    // Measured 2026-10-12: with the anti-sanction resolvers silent on port 53 while HTTPS 443 to
    // Google was open, the scan banner still claimed the internet or the route to Google was
    // unavailable. The chain was: GeminiClient prefixes the transport verdict label, this classifier
    // matched that label as a connectivity marker, and the NoConnectivity sentence did the accusing.
    //
    // Nothing here types user-facing text. The message under test is built by the very labeller
    // production uses, and every expected string is read out of a production constant, so no
    // remembered copy can satisfy the assertion -- which is the point of the guard.

    /** The message shape GeminiClient's transport branch really builds for a DNS-only verdict. */
    private fun dnsOnlyTransportMessage(): String =
        probeFailureLabelFa(GeminiProbeVerdict.DnsResolutionFailed) +
            " (java.net.UnknownHostException: generativelanguage.googleapis.com)"

    @Test
    fun aDnsOnlyVerdictIsDnsBlockedAndNotTheInternetAccusation() {
        val message = dnsOnlyTransportMessage()
        val reason = ReceiptVisionScanner.classifyVisionFailure(message, false)
        assertEquals(
            "a resolver that stayed silent is not proof the internet is gone",
            VisionUnavailableReason.DnsBlocked,
            reason,
        )
        assertNotEquals(VisionUnavailableReason.NoConnectivity, reason)
    }

    /**
     * The sentence the user gets for DnsBlocked must be the measured fact and may not be the outage
     * claim -- compared against the constants, never against a copy this file retypes.
     */
    @Test
    fun theDnsBlockedSentenceNamesTheResolversNotTheInternet() {
        val dnsSentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA
            .getValue(VisionUnavailableReason.DnsBlocked)
        val outageSentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA
            .getValue(VisionUnavailableReason.NoConnectivity)

        assertNotEquals(
            "the DNS bucket may not borrow the sentence that accuses the internet",
            outageSentence,
            dnsSentence,
        )
        assertTrue(
            "the sentence has to be the anti-sanction headline itself, by reference",
            dnsSentence.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )
        assertFalse(
            "no internet accusation may be hiding inside it",
            dnsSentence.contains(AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA),
        )
    }

    // ---- B-62: the unlabelled English resolver phrase stops accusing the internet --------------
    //
    // B-45 took the DNS verdict out of the connectivity marker list but left one hand-typed English
    // literal inside that list. A message shaped like the device resolver's own words, and carrying no
    // label at all, was still matched as a route failure and still got the sentence that accuses the
    // internet and the route to Google. That literal is now a needle for the DNS decision, which runs
    // before this list is read. As in the section above, nothing here types user-facing text: the
    // message is the production needle and both sentences are read out of production constants.

    /**
     * The shape that survived the previous fix: only the English phrase, no label. It must resolve to
     * the resolver reason whose sentence names the resolvers, while a genuine route shape keeps the
     * route reason so this cannot degenerate into "everything is a DNS problem".
     */
    @Test
    fun aResolverPhraseWithNoPersianLabelIsDnsBlockedAndNotTheInternetAccusation() {
        val message = ReceiptVisionScanner.RESOLVER_SILENCE_MARKER_EN
        assertFalse(
            "the message has to stay unlabelled, or this case tests the wrong shape",
            message.contains(probeFailureLabelFa(GeminiProbeVerdict.DnsResolutionFailed)),
        )

        val reason = ReceiptVisionScanner.classifyVisionFailure(message, false)
        assertEquals(
            "a resolver that answered nothing is a resolver, label or no label",
            VisionUnavailableReason.DnsBlocked,
            reason,
        )
        assertNotEquals(VisionUnavailableReason.NoConnectivity, reason)

        val sentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA.getValue(reason)
        assertTrue(
            "the sentence shown for that reason is the resolver headline itself, by reference",
            sentence.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )
        assertFalse(
            "and it carries no internet accusation anywhere inside it",
            sentence.contains(AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA),
        )

        // The device never emits the phrase bare: its HTTP stack appends its own connect-failure
        // parenthetical, which is itself a connectivity marker. Two witnesses in one message, so the
        // resolver one has to win by ordering, not by absence.
        val twoWitnessMessage = ReceiptVisionScanner.RESOLVER_SILENCE_MARKER_EN +
            " \"generativelanguage.googleapis.com\" (failed to connect to" +
            " generativelanguage.googleapis.com/142.250.73.106)"
        // The parenthetical is not decoration. Take the resolver half away and the very same text
        // is a route failure -- a verdict read out of production's marker list, not from a literal
        // this file retypes, so the assertion goes red if that marker ever stops matching.
        val connectOnly = twoWitnessMessage.replace(ReceiptVisionScanner.RESOLVER_SILENCE_MARKER_EN, "")
        assertEquals(
            "the same message minus the resolver witness is a route failure, by production's own list",
            VisionUnavailableReason.NoConnectivity,
            ReceiptVisionScanner.classifyVisionFailure(connectOnly, false),
        )
        assertEquals(
            "the resolver witness outranks the connect-failure marker in the same message",
            VisionUnavailableReason.DnsBlocked,
            ReceiptVisionScanner.classifyVisionFailure(twoWitnessMessage, false),
        )

        assertEquals(
            "a timeout is still a route failure and may not be swept into the resolver bucket",
            VisionUnavailableReason.NoConnectivity,
            ReceiptVisionScanner.classifyVisionFailure(
                probeFailureLabelFa(GeminiProbeVerdict.TimedOut),
                false,
            ),
        )
    }

    // ---- B-73: the app's own resolver sentence stops accusing the internet ---------------------
    //
    // B-45 gave the resolver needles priority over the connectivity markers and B-62 added the
    // device's own English phrase, but the sentence this app composes for a silent resolver
    // (AntiSanctionDns.dnsFailureMessage, built on DNS_FAILURE_HEADLINE_FA) was never one of
    // them. A message carrying nothing else fell through to the connectivity scan, or to the
    // refusal bucket, and the card that then accused the internet contradicted the resolver fact
    // printed above it. Reproduced on the desk 2026-10-13 by b73-01, with every string sliced out
    // of the source. As in the two sections above, nothing here types user-facing text: the
    // message under test is the one production composes and every expected sentence is read out
    // of a production constant, so no remembered copy can satisfy the assertion.

    /** The bare headline: the shape the app writes when only the resolvers stayed silent. */
    @Test
    fun theAppsOwnDnsHeadlineAloneIsDnsBlockedAndNotTheInternetAccusation() {
        val reason = ReceiptVisionScanner.classifyVisionFailure(
            AntiSanctionDns.DNS_FAILURE_HEADLINE_FA,
            false,
        )
        assertEquals(
            "a sentence the app wrote about its own resolvers is not a stranger to its classifier",
            VisionUnavailableReason.DnsBlocked,
            reason,
        )
        assertNotEquals(VisionUnavailableReason.NoConnectivity, reason)

        val sentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA.getValue(reason)
        assertEquals(
            "the user reads the resolver headline back, by reference to that same constant",
            AntiSanctionDns.DNS_FAILURE_HEADLINE_FA,
            sentence,
        )
        assertFalse(
            "and no internet accusation is hiding inside the sentence shown",
            sentence.contains(AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA),
        )
    }

    /**
     * The shape the transport layer really hands over: the official transport label in front, this
     * app's own resolver sentence inside it. The label is itself a connectivity marker, so the two
     * witnesses race and the resolver one has to win by ordering, not by absence.
     */
    @Test
    fun theAppsOwnDnsHeadlineInsideATransportMessageIsStillDnsBlocked() {
        val transportLabel = probeFailureLabelFa(GeminiProbeVerdict.TransportError)
        val unansweredServerIp = "178.22.122.100"

        // Not decoration: take the app's own sentence away and this very text is a route failure, a
        // verdict read out of production's marker list rather than a literal this file retypes.
        assertEquals(
            "the transport label alone stays a route failure, so this case cannot pass by accident",
            VisionUnavailableReason.NoConnectivity,
            ReceiptVisionScanner.classifyVisionFailure(transportLabel, false),
        )

        val dnsOnlyMessage = AntiSanctionDns.dnsFailureMessage(listOf(unansweredServerIp))
        val message = "$transportLabel ($dnsOnlyMessage)"
        assertTrue(
            "the message production composes does carry the headline it is built from",
            message.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )

        val reason = ReceiptVisionScanner.classifyVisionFailure(message, false)
        assertEquals(
            "the app's own resolver sentence outranks the transport label it travelled under",
            VisionUnavailableReason.DnsBlocked,
            reason,
        )
        assertNotEquals(VisionUnavailableReason.NoConnectivity, reason)

        val sentence = ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA.getValue(reason)
        assertTrue(
            "the sentence for that reason is the resolver headline itself, by reference",
            sentence.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )
        assertFalse(
            "so one card cannot accuse the internet in the same breath as the resolvers",
            sentence.contains(AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA),
        )

        // And the fix is not a blanket silence: when HTTPS 443 was measured closed, the same
        // composer writes the outage sentence and no headline at all. That belongs on the route
        // bucket, and B-78 put the outage sentence itself into the connectivity markers, so it is
        // asserted by name here instead of only by staying out of the resolver bucket.
        val outageMessage = AntiSanctionDns.dnsFailureMessage(
            listOf(unansweredServerIp),
            port443Reachable = false,
        )
        assertFalse(
            "a measured-closed 443 carries no resolver headline to match on",
            outageMessage.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA),
        )
        val outageReason = ReceiptVisionScanner.classifyVisionFailure(outageMessage, false)
        assertEquals(
            "a measured-closed 443 is a route failure, not a Google refusal of a request never sent",
            VisionUnavailableReason.NoConnectivity,
            outageReason,
        )
        assertTrue(
            "and the sentence the user reads for it is this app's own outage sentence, by reference",
            ReceiptVisionScanner.UNAVAILABLE_MESSAGES_FA
                .getValue(outageReason)
                .contains(AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA),
        )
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

    /** Priority is untouched: the sanction flag and a Google 5xx still outrank the DNS label. */
    @Test
    fun sanctionAndServerStatusStillOutrankTheDnsLabel() {
        val message = dnsOnlyTransportMessage()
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

    // ---- ۸: فال‌بک محلی با برچسب محدودیتِ خطِ لاتین -------------------------------------------

    @Test
    fun localEngineAmountIsLabelledLimitedNotHighAccuracy() {
        val receipt = """
            فروشنده: Shop 7
            Card: 6037-9918-1234-5678
            Amount: 2,500,000 Rials
            Date: 1403/07/12
        """.trimIndent()

        val result = ReceiptVisionScanner.localReadingFrom(ReceiptOcrProcessor().processText(receipt))
        val reading = assertRecognised(result)

        assertEquals(ReadingEngine.LocalMlKit, reading.engine)
        assertEquals(2500000L, reading.amountRial)
        assertTrue("موتور آفلاین باید محدودیت خود را در داده بگوید", reading.limitationsFa.isNotEmpty())
        assertTrue(
            "صراحت: recognizer بومی خط لاتین است",
            reading.limitationsFa.any { it.contains("لاتین") && it.contains("فارسی") },
        )
        // Replaces a containsAll of the list against the constant it was built from: that could only
        // redden if the constant itself shrank. These three assert what a reader checks on the card:
        // the printed list starts with exactly the constant's sentences in order, both engine tokens
        // survive on the printed lines, and no line is blank.
        assertTrue(
            "محدودیت‌های چاپ‌شده باید با همان جمله‌های ثابتِ اسکنر و به همان ترتیب شروع شوند",
            reading.limitationsFa.size >= ReceiptVisionScanner.LOCAL_ENGINE_LIMITATIONS_FA.size &&
                reading.limitationsFa.take(ReceiptVisionScanner.LOCAL_ENGINE_LIMITATIONS_FA.size) ==
                ReceiptVisionScanner.LOCAL_ENGINE_LIMITATIONS_FA,
        )
        assertTrue(
            "محدودیت‌های چاپ‌شده باید هر دو نشانه‌ی موتور را داشته باشند: یک سطر با ML Kit و یک سطر با ASCII",
            reading.limitationsFa.any { it.contains("ML Kit") } &&
                reading.limitationsFa.any { it.contains("ASCII") },
        )
        assertTrue(
            "محدودیت‌های چاپ‌شده نباید سطرِ خالی داشته باشند",
            reading.limitationsFa.none { it.isBlank() },
        )
        assertTrue(ReadingEngine.LocalMlKit.labelFa.contains("لاتین"))
        assertFalse(ReadingEngine.GeminiVision.labelFa.contains("محدود"))
    }

    @Test
    fun localEngineReportsAmbiguityInsteadOfHidingIt() {
        val invoice = """
            فروشگاه شهروند
            مبلغ خرید: 15,000,000 ریال
            تخفیف: 2,000,000 ریال
            مالیات: 1,170,000 ریال
            مبلغ قابل پرداخت: 14,170,000 ریال
        """.trimIndent()

        val reading = assertRecognised(
            ReceiptVisionScanner.localReadingFrom(ReceiptOcrProcessor().processText(invoice))
        )
        assertEquals(14170000L, reading.amountRial)
        assertTrue("اگر چند عدد هست، باید در داده باشد", reading.alternativeNumberCount > 0)
        assertTrue(
            "برچسب ابهام هم کنار محدودیت بیاید",
            reading.limitationsFa.any { it.contains("قطعی نیست") },
        )
    }

    @Test
    fun localEngineWithNoNumberAtAllIsNoAmountFoundNotAnEmptySuccess() {
        val emptyScan = OcrResult(primaryCandidate = null, rawText = "فروشگاه بدون هیچ رقمی")
        val result = ReceiptVisionScanner.localReadingFrom(emptyScan)

        val deadEnd = result as? VisionScanResult.NoAmountFound
        assertNotNull("نباید هیچ مبلغی ساخته می‌شد", deadEnd)
        assertEquals(ReadingEngine.LocalMlKit, deadEnd!!.engine)
        assertEquals("فروشگاه بدون هیچ رقمی", deadEnd.rawText)
        assertTrue(deadEnd.detailFa.isNotBlank())
    }

    @Test
    fun localEngineNeverSilentlyDividesATomanAmount() {
        val candidate = OcrCandidate(amount = 150000L, formattedText = "150,000", confidence = 90, currencyUnit = "تومان")
        val reading = assertRecognised(
            ReceiptVisionScanner.localReadingFrom(OcrResult(primaryCandidate = candidate, rawText = "فاکتور"))
        )
        assertEquals(150000L, reading.amountRial)
        assertEquals("تومان", reading.reportedUnitFa)
        assertTrue(reading.amountMayBeToman)
    }

    // ---- ۸ب: شمارشِ رقیب و شاهدِ خام، همان‌طور که کاربر می‌خواند -------------------------------

    /**
     * B-27 — شمارشِ عددهای رقیب از قیفِ نمایشی می‌گذرد.
     *
     * این سطر از `limitationsFa` به `LimitationsPanel` در `ScanScreen.kt` می‌رسد، پس رقمِ آن
     * چیزی است که کاربر روی صفحه می‌بیند. `rivals` یک `Int` خام بود، یعنی «3 عدد دیگر» در پیغامی
     * که بقیه‌اش فارسی است، با رقمِ لاتین چاپ می‌شد.
     */
    @Test
    fun theRivalCountIsWrittenInTheSameGlyphsAsTheAmount() {
        val rival = OcrCandidate(amount = 20_000L, formattedText = "20,000", confidence = 70)
        val scan = OcrResult(
            primaryCandidate = OcrCandidate(amount = 2_500_000L, formattedText = "2,500,000", confidence = 90),
            alternatives = List(3) { rival },
            rawText = "فاکتور",
        )

        val line = assertRecognised(ReceiptVisionScanner.localReadingFrom(scan)).limitationsFa
            .single { it.contains("قطعی نیست") }

        assertTrue("شمارش از قیف نگذشته -> $line", line.contains(PersianNumberUtil.toPersianAmount(3L)))
        assertFalse("رقمِ لاتین در جملهٔ فارسی مانده -> $line", line.any { it in '0'..'9' })
        assertEquals("قیف باید سه را با رقمِ فارسی بنویسد", "\u06F3", PersianNumberUtil.toPersianAmount(3L))
    }

    /** شمارشِ دورقمی هم از همان قیف می‌گذرد؛ اگر نگذرد، سطر دو جور رقم کنار هم می‌گیرد. */
    @Test
    fun aTwoDigitRivalCountIsNotLeftInLatinFiguresEither() {
        val rival = OcrCandidate(amount = 20_000L, formattedText = "20,000", confidence = 70)
        val scan = OcrResult(
            primaryCandidate = OcrCandidate(amount = 2_500_000L, formattedText = "2,500,000", confidence = 90),
            alternatives = List(12) { rival },
            rawText = "فاکتور",
        )

        val line = assertRecognised(ReceiptVisionScanner.localReadingFrom(scan)).limitationsFa
            .single { it.contains("قطعی نیست") }

        assertTrue("دورقمیِ شمارش از قیف نگذشته -> $line", line.contains(PersianNumberUtil.toPersianAmount(12L)))
        assertFalse("رقمِ لاتین در جملهٔ فارسی مانده -> $line", line.any { it in '0'..'9' })
    }

    /** شاخهٔ بی‌رقیب هیچ سطرِ ابهامی نمی‌سازد؛ شمارشِ صفر، «صفر عدد دیگر» نیست. */
    @Test
    fun anUncontestedLocalReadBuildsNoRivalLine() {
        val scan = OcrResult(
            primaryCandidate = OcrCandidate(amount = 2_500_000L, formattedText = "2,500,000", confidence = 90),
            rawText = "فاکتور",
        )
        val reading = assertRecognised(ReceiptVisionScanner.localReadingFrom(scan))

        assertEquals(0, reading.alternativeNumberCount)
        assertFalse(reading.limitationsFa.any { it.contains("قطعی نیست") })
    }

    /**
     * B-27 — شاهدِ خامِ سیستم می‌ماند، ولی بندِ فارسی را نمی‌شکافد.
     *
     * خودِ `fallbackToLocal` این رشته را می‌سازد و به یک `Bitmap` و یک فراخوانیِ معلق نیاز دارد، پس
     * روی JVM باز نیست؛ اینجا همان شکلِ جمله پین می‌شود: یک جملهٔ فارسیِ یکپارچه، و متنِ انگلیسیِ
     * جدا و داخل پرانتز پس از آن. نه متنِ موتور حذف می‌شود نه چیزی به‌جای آن نوشته می‌شود — آن تنها
     * چیزی است که می‌گوید چه افتاد.
     */
    @Test
    fun theLocalEngineFailureKeepsTheRawWitnessInItsOwnParentheses() {
        val english = "ML Kit model download failed: connection closed"
        val shown = ReceiptVisionScanner.localEngineFailureFa(english)

        assertTrue("شاهدِ خام دست‌نخورده نمانده -> $shown", shown.contains(english))
        assertTrue("پاسخ با پرانتز بسته نمی‌شود -> $shown", shown.endsWith(")"))
        val persianClause = shown.substringBefore('(')
        assertFalse(
            "واژهٔ انگلیسی وسطِ بندِ فارسی نشسته -> $persianClause",
            persianClause.any { it.isLetter() && it.code < 0x0080 },
        )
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
        // pipeline (and the offline engine, and localReadingFrom's no-amount miss, build the same
        // defaulted field): the obstacle fact is absent, so the UI can no longer render a crash as
        // "your photo is blurry" by sniffing detailFa.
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

    private fun assertRecognised(result: VisionScanResult): ReceiptReading {
        assertTrue("انتظار Recognised بود، دریافت: $result", result is VisionScanResult.Recognised)
        return (result as VisionScanResult.Recognised).reading
    }

    private fun assertMalformed(result: VisionScanResult, raw: String): VisionScanResult.MalformedModelOutput {
        assertTrue("انتظار MalformedModelOutput بود، دریافت: $result", result is VisionScanResult.MalformedModelOutput)
        val malformed = result as VisionScanResult.MalformedModelOutput
        assertEquals("متن خام مدل باید همان ورودی بماند", raw, malformed.raw)
        assertTrue("رد شدن باید دلیل داشته باشد", !malformed.problemFa.isNullOrBlank())
        assertNull("هیچ مبلغی در شاخهٔ ردشده ساخته نمی‌شود", malformed.localFallback)
        return malformed
    }
}
