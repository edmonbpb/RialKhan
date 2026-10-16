package com.rialkhan.app

import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * تست‌های واحد جامع موتور پردازش OCR رسید بانکی (مطابق با TEST_PLAN.md §2 و TEST_INFRA.md)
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
        // رقم 14030712 هرگز کاندیدا نمی‌شود; مبلغ رقم را با فاصله می‌گیرد و اسلش را نمی‌گیرد.
        // پس در این تست رقم 1403 کاندیدا نمی‌شود; این رقم پیش از اسلش است و فیلترٔ تاریخ را می‌گیرد.
        assertFalse("تاریخ نباید در لیست مبالغ کاندیدا باشد", result.allCandidates.any { it.amount == 1403L })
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

    /**
     * تست متدهای کمکی و ارزیابی استاتیک
     */
    @Test
    fun testStaticExtractorKeepsItsContract() {
        val candidates = ReceiptOcrProcessor.extractCandidatesFromText("مبلغ: 50,000 ریال")
        assertEquals(1, candidates.size)
        assertEquals(50000L, candidates.first().amount)
    }

    // =========================================================================
    // EMPIRICAL CHALLENGE SUITE (M2 CHALLENGER 2)
    // =========================================================================

    /**
     * چالش تجربی ۱: تست جامع محافظت از شماره کارت‌های ۱۶ رقمی در تمامی قالب‌ها
     */
    @Test
    fun testStress_cardNumber_allFormats() {
        val testCards = listOf(
            "6037-9918-1234-5678",
            "6037 9918 1234 5678",
            "6037991812345678",
            "۶۰۳۷-۹۹۱۸-۱۲۳۴-۵۶۷۸",
            "۶۰۳۷ ۹۹۱۸ ۱۲۳۴ ۵۶۷۸",
            "۶۰۳۷۹۹۱۸۱۲۳۴۵۶۷۸",
            "٦٠٣٧-٩٩١٨-١٢٣٤-٥٦٧٨",
            "٦٠٣٧ ٩٩١٨ ١٢٣٤ ٥٦٧٨"
        )

        for (card in testCards) {
            val receipt = """
                بانک ملی ایران
                رسید مشتری
                شماره کارت: $card
                مبلغ تراکنش: 1,500,000 ریال
                وضعیت: موفق
            """.trimIndent()

            val result = processor.processText(receipt)

            assertTrue("کارت $card باید در لیست کارت‌های فیلترشده باشد", result.filteredCardNumbers.isNotEmpty())
            assertNotNull("مبلغ تراکنش باید پیدا شود", result.primaryCandidate)
            assertEquals("مبلغ استخراج‌شده باید ۱,۵۰۰,۰۰۰ باشد نه شماره کارت", 1500000L, result.primaryCandidate!!.amount)
            assertFalse("شماره کارت نباید هرگز در لیست کاندیداها باشد", result.allCandidates.any {
                it.amount == 6037991812345678L || it.amount == 6037L || it.amount == 5678L
            })
        }
    }

    /**
     * چالش تجربی ۱.۲: رسید حاوی شماره کارت بدون مبلغ نباید هیچ مبلغی برگرداند
     */
    @Test
    fun testStress_cardNumber_standaloneNoAmount() {
        val receipt = """
            بانک سپه
            اطلاعات کارت مشتری
            شماره کارت: 6037 9918 1234 5678
            پذیرنده: فروشگاه مرکزی
        """.trimIndent()

        val result = processor.processText(receipt)

        assertFalse("نباید هیچ مبلغی پیدا شود", result.hasAmount)
        assertNull("کاندیدای اصلی باید نال باشد", result.primaryCandidate)
        assertTrue("لیست کاندیداها باید خالی باشد", result.allCandidates.isEmpty())
        assertEquals("شماره کارت باید شناسایی و فیلتر شده باشد", 1, result.filteredCardNumbers.size)
    }

    /**
     * چالش تجربی ۱.۳: رسید انتقال کارت به کارت با دو شماره کارت ۱۶ رقمی
     */
    @Test
    fun testStress_cardNumber_multipleCards() {
        val receipt = """
            انتقال وجه شتابی
            کارت مبدا: 6037-9918-1234-5678
            کارت مقصد: 5892 1011 2345 6789
            مبلغ: 12,000,000 ریال
            پیگیری: 456789
        """.trimIndent()

        val result = processor.processText(receipt)

        assertNotNull(result.primaryCandidate)
        assertEquals(12000000L, result.primaryCandidate!!.amount)
        assertEquals("هر دو کارت باید فیلتر شوند", 2, result.filteredCardNumbers.size)
        assertFalse(result.allCandidates.any { it.amount == 6037991812345678L || it.amount == 5892101123456789L })
    }

    /**
     * چالش تجربی ۲: تست جامع محافظت از تاریخ‌های شمسی و میلادی در تمامی قالب‌ها
     */
    @Test
    fun testStress_dateShielding_allFormats() {
        val testDates = listOf(
            "1403/07/12",
            "1403-07-12",
            "1403.07.12",
            "14030712",
            "1403/7/12",
            "۱۴۰۳/۰۷/۱۲",
            "۱۴۰۳۰۷۱۲",
            "2024/10/03",
            "2024-10-03",
            "2024.10.03",
            "۲۰۲۴/۱۰/۰۳"
        )

        for (dateStr in testDates) {
            val receipt = """
                فروشگاه افق
                تاریخ فاکتور: $dateStr
                زمان: 12:30
                مبلغ کل: 890,000 ریال
            """.trimIndent()

            val result = processor.processText(receipt)

            assertTrue("تاریخ $dateStr باید فیلتر شده باشد", result.filteredDates.isNotEmpty())
            assertNotNull("مبلغ باید استخراج شده باشد", result.primaryCandidate)
            assertEquals("مبلغ استخراج‌شده باید ۸۹۰,۰۰۰ ریال باشد", 890000L, result.primaryCandidate!!.amount)
            assertFalse("تاریخ نباید هرگز به عنوان مبلغ استخراج شود", result.allCandidates.any {
                it.amount == 14030712L || it.amount == 20241003L || it.amount == 1403712L
            })
        }
    }

    /**
     * چالش تجربی ۲.۲: رسید فقط شامل تاریخ بدون مبلغ
     */
    @Test
    fun testStress_dateShielding_standaloneDateNoAmount() {
        val receipt = """
            برگه نوبت‌دهی
            تاریخ: 1403/07/12
            زمان مراجعه: 10:15
        """.trimIndent()

        val result = processor.processText(receipt)

        assertFalse("نباید مبلغی استخراج شود", result.hasAmount)
        assertNull(result.primaryCandidate)
        assertTrue(result.allCandidates.isEmpty())
        assertTrue("تاریخ باید شناسایی و فیلتر شده باشد", result.filteredDates.isNotEmpty())
    }

    /**
     * چالش تجربی ۲.۳: تاریخ و مبلغ در یک خط مشترک
     */
    @Test
    fun testStress_dateShielding_sameLineAsAmount() {
        val receipt = """
            تاریخ: 1403/07/12 مبلغ: 450,000 ریال
        """.trimIndent()

        val result = processor.processText(receipt)

        assertNotNull(result.primaryCandidate)
        assertEquals(450000L, result.primaryCandidate!!.amount)
        assertEquals(1, result.filteredDates.size)
        // رقم 14030712 هرگز کاندیدا نمی‌شود; مبلغ رقم را با فاصله می‌گیرد و اسلش را نمی‌گیرد.
        // پس در این تست رقم 1403 کاندیدا نمی‌شود; این رقم پیش از اسلش است و فیلترٔ تاریخ را می‌گیرد.
        assertFalse("تاریخ نباید در لیست مبالغ کاندیدا باشد", result.allCandidates.any { it.amount == 1403L })
    }

    /**
     * چالش تجربی ۳.۱: رتبه‌بندی چندمبلغی استاندارد (خرید، تخفیف، مالیات، قابل پرداخت)
     */
    @Test
    fun testStress_multiAmountRanking_standardOrder() {
        val invoice = """
            فروشگاه شهروند
            مبلغ خرید: 15,000,000 ریال
            تخفیف: 2,000,000 ریال
            مالیات: 1,170,000 ریال
            مبلغ قابل پرداخت: 14,170,000 ریال
        """.trimIndent()

        val result = processor.processText(invoice)

        assertNotNull(result.primaryCandidate)
        assertEquals("مبلغ قابل پرداخت باید بالاترین رتبه را کسب کند", 14170000L, result.primaryCandidate!!.amount)
        assertTrue(result.primaryCandidate!!.label?.contains("قابل پرداخت") == true)
        assertEquals(3, result.alternatives.size)
    }

    /**
     * چالش تجربی ۳.۲: رتبه‌بندی در صورت قرارگیری «مبلغ قابل پرداخت» در ابتدای لیست مبالغ
     */
    @Test
    fun testStress_multiAmountRanking_payableFirst() {
        val invoice = """
            صورتحساب فروش
            مبلغ قابل پرداخت: 14,170,000 ریال
            مالیات: 1,170,000 ریال
            تخفیف: 2,000,000 ریال
            مبلغ خرید: 15,000,000 ریال
        """.trimIndent()

        val result = processor.processText(invoice)

        assertNotNull(result.primaryCandidate)
        assertEquals("مبلغ قابل پرداخت در ابتدای سند باید رتبه ۱ باشد", 14170000L, result.primaryCandidate!!.amount)
        assertTrue(result.primaryCandidate!!.label?.contains("قابل پرداخت") == true)
    }

    /**
     * چالش تجربی ۳.۳: مجاورت مستقیم «مبلغ خرید» با «مبلغ قابل پرداخت»
     * در این سناریو مبلغ خرید (۲۰,۰۰۰,۰۰۰) بزرگتر از مبلغ قابل پرداخت (۱۴,۱۷۰,۰۰۰) است.
     * سیستم تحت هیچ شرایطی نباید مبلغ خرید را به جای مبلغ قابل پرداخت برگزیند.
     */
    @Test
    fun testStress_multiAmountRanking_purchaseAdjacentToPayable() {
        val invoice = """
            هایپراستار
            مبلغ خرید: 20,000,000 ریال
            مبلغ قابل پرداخت: 14,170,000 ریال
            تخفیف: 6,000,000 ریال
            مالیات: 170,000 ریال
        """.trimIndent()

        val result = processor.processText(invoice)

        assertNotNull(result.primaryCandidate)
        assertEquals("کاندیدای برتر باید مبلغ قابل پرداخت باشد حتی اگر در خط مجاور مبلغ خرید بزرگتر باشد", 14170000L, result.primaryCandidate!!.amount)
        assertTrue(result.primaryCandidate!!.label?.contains("قابل پرداخت") == true)
    }

    /**
     * چالش تجربی ۳.۴: فاکتور با ارقام فارسی و مبلغ خرید بالاتر
     */
    @Test
    fun testStress_multiAmountRanking_persianDigitsHighPurchase() {
        val invoice = """
            فروشگاه اتکا
            مبلغ کل خرید: ۵۰,۰۰۰,۰۰۰ ریال
            تخفیف ویژه: ۵,۰۰۰,۰۰۰ ریال
            مالیات ارزش افزوده: ۴,۰۵۰,۰۰۰ ریال
            مبلغ نهایی قابل پرداخت: ۴۹,۰۵۰,۰۰۰ ریال
        """.trimIndent()

        val result = processor.processText(invoice)

        assertNotNull(result.primaryCandidate)
        assertEquals("مبلغ قابل پرداخت ۴۹,۰۵۰,۰۰۰ باید رتبه نخست باشد", 49050000L, result.primaryCandidate!!.amount)
        assertTrue(result.primaryCandidate!!.label?.contains("قابل پرداخت") == true)
    }

    // =========================================================================
    // واحدِ پول: سه حالت، نه دو (T-3)
    //
    // واحدِ غلط دقیقاً یک خطای ده‌برابری است که با اطمینان خوانده می‌شود، پس این بخش همان سه حالت
    // را می‌سنجد: واژهٔ تومان (فارسی یا لاتین) → تومان، واژهٔ ریال → ریال، و نبودِ شاهد → نامشخص.
    // =========================================================================

    /**
     * واژهٔ واحدِ لاتین همان واحدِ فارسی است. «Toman» در «تومان» نمی‌آید، پس پیش از این یک مبلغِ
     * لاتین‌برچسبِ تومان ریال خوانده می‌شد — ده‌برابر کوچک‌تر، با کاملِ اطمینان.
     */
    @Test
    fun testUnit_latinTomanLabelIsTomanNotRial() {
        val receipt = """
            Shop 7 - Terminal 4471
            Amount: 150,000 Toman
            Date: 1403-07-12
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertEquals(150_000L, result.primaryCandidate!!.amount)
        assertEquals(
            "برچسبِ لاتینِ Toman یعنی تومان، نه ریال",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            result.primaryCandidate!!.currencyUnit,
        )
    }

    /** مخففِ «TMN» هم واحدِ تومان است. */
    @Test
    fun testUnit_tmnAbbreviationIsToman() {
        val receipt = """
            Store 12
            Total 150,000 TMN
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertEquals(ReceiptOcrProcessor.TOMAN_UNIT_FA, result.primaryCandidate!!.currencyUnit)
    }

    /** واژهٔ کاملِ ریال (و جمعش) همان ریال است. */
    @Test
    fun testUnit_latinRialLabelIsRial() {
        val receipt = """
            Store 12
            Total: 2,500,000 Rials
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertEquals(ReceiptOcrProcessor.RIAL_UNIT_FA, result.primaryCandidate!!.currencyUnit)
    }

    /**
     * نبودِ هر واژهٔ واحد، «ریال» نیست: واحد نامشخص می‌ماند و فراخوان باید بپرسد.
     */
    @Test
    fun testUnit_noUnitWordAnywhereIsUnknownNotRial() {
        val receipt = """
            فروشگاه نمونه
            مبلغ: 150,000
            ساعت کاری 14:30
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertNull("هیچ شاهدی برای واحد نبود؛ پس نامشخص", result.primaryCandidate!!.currencyUnit)
    }

    /** «MATERIAL» با «Rial» هم‌خوانی بی‌ربط می‌گیرد؛ واژهٔ لاتین باید کامل باشد. */
    @Test
    fun testUnit_latinSubstringInsideAWordIsNotAUnit() {
        val receipt = """
            MATERIAL PURCHASE
            Total: 150,000
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertNull("زیررشتهٔ rial در MATERIAL واحد نمی‌سازد", result.primaryCandidate!!.currencyUnit)
    }

    /**
     * هر دو واژه در یک مجاورت: برنده آن است که به رقم نزدیک‌تر است. پیش از این «ریال» اول فهرست
     * بود و همیشه می‌برد.
     */
    @Test
    fun testUnit_nearestWordToTheDigitsWins() {
        val tomanClose = """
            فاکتور فروش
            مبلغ: 150,000 تومان (سایر اعداد ممکن است به ریال باشد)
        """.trimIndent()
        assertEquals(
            "تومان به رقم نزدیک‌تر است",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            processor.processText(tomanClose).primaryCandidate!!.currencyUnit,
        )

        val rialClose = """
            فاکتور فروش
            مبلغ: 150,000 ریال (سایر اعداد ممکن است به تومان باشد)
        """.trimIndent()
        assertEquals(
            "ریال به رقم نزدیک‌تر است",
            ReceiptOcrProcessor.RIAL_UNIT_FA,
            processor.processText(rialClose).primaryCandidate!!.currencyUnit,
        )
    }

    /** خطِ خودِ رقم از خطِ بالا و پایین نزدیک‌تر است. */
    @Test
    fun testUnit_amountLineBeatsNeighbourLine() {
        val receipt = """
            ریال
            مبلغ: 150,000 تومان
        """.trimIndent()

        assertEquals(
            "واژهٔ هم‌خطِ رقم بر واژهٔ خطِ بالا می‌چربد",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            processor.processText(receipt).primaryCandidate!!.currencyUnit,
        )
    }

    /**
     * دو واژه در یک فاصله (ریال در خطِ بالا، تومان در خطِ پایینِ رقم): تساوی، حدس نیست. نامشخص
     * می‌ماند تا کاربر بگوید.
     */
    @Test
    fun testUnit_twoUnitsAtEqualDistanceAreUnknown() {
        val receipt = """
            ریال
            150,000
            تومان
        """.trimIndent()

        val result = processor.processText(receipt)
        assertNotNull(result.primaryCandidate)
        assertEquals(150_000L, result.primaryCandidate!!.amount)
        assertNull("دو شاهدِ هم‌فاصله واحد را تعیین نمی‌کنند", result.primaryCandidate!!.currencyUnit)
    }

    /** واحدِ پیش‌فرضِ [OcrCandidate] باید نامشخص باشد، نه یک ادعای بی‌شاهد. */
    @Test
    fun testUnit_candidateDefaultCurrencyUnitIsUnknown() {
        val bare = OcrCandidate(amount = 150_000L, formattedText = "150,000", confidence = 50)
        assertNull("یک کاندیدای بی‌واحد نباید ریال باشد", bare.currencyUnit)
    }

    /** تابعِ خالصِ واحد، مستقیم و بدون تصویر. */
    @Test
    fun testUnit_nearestUnitInIsTheOnlyRule() {
        val amount = "150,000"
        val lines = listOf("ریال", "مبلغ: $amount", "قیمت")
        assertEquals(
            "واژهٔ خطِ مجاور هم شمرده می‌شود",
            ReceiptOcrProcessor.RIAL_UNIT_FA,
            ReceiptOcrProcessor.nearestUnitIn(amount, lines, anchorLineIndex = 1),
        )
        assertEquals(
            "در یک خط، واژهٔ نزدیک‌تر به رقم برنده است",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("", "$amount تومان و نه ریال", ""), anchorLineIndex = 1),
        )
        assertEquals(
            "همان خط، همان قاعده با واژهٔ دیگر",
            ReceiptOcrProcessor.RIAL_UNIT_FA,
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("", "$amount ریال و نه تومان", ""), anchorLineIndex = 1),
        )
        assertNull(
            "هیچ واژه‌ای در هیچ خط نیست",
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("فروشگاه", "مبلغ: $amount", "سپاس"), anchorLineIndex = 1),
        )
        assertNull(
            "تساویِ دو واژه در دو خطِ هم‌فاصله",
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("ریال", "مبلغ: $amount", "تومان"), anchorLineIndex = 1),
        )
        assertEquals(
            "واژهٔ لاتینِ کامل هم شمرده می‌شود",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("", "Total $amount Toman", ""), anchorLineIndex = 1),
        )
        assertNull(
            "زیررشتهٔ لاتین در دلِ یک واژهٔ دیگر واحد نیست",
            ReceiptOcrProcessor.nearestUnitIn(amount, listOf("", "MATERIAL $amount", ""), anchorLineIndex = 1),
        )
    }

    /** ارقامِ فارسی روی رسید، خط را برای کاندیدای لاتین لنگ نمی‌کند. */
    @Test
    fun testUnit_persianDigitsLineStillFindsItsUnit() {
        val receipt = """
            فروشگاه باران
            مبلغ: ۱۵۰,۰۰۰ تومان
        """.trimIndent()

        assertEquals(
            "واحد از خطِ ارقام فارسی هم خوانده می‌شود",
            ReceiptOcrProcessor.TOMAN_UNIT_FA,
            processor.processText(receipt).primaryCandidate!!.currencyUnit,
        )
    }

    /**
     * A mobile number written in groups must not put any single group on a receipt card as an amount.
     * Pure text, so a plain JUnit case can hold this the way a device run holds the owner receipt.
     */
    @Test
    fun spacedMobileNumberLeavesNoCandidateThatIsOnlyOneOfItsPieces() {
        val spaced = "0912 345 6789"
        val digits = spaced.replace(" ", "")
        val amounts = ReceiptOcrProcessor.extractCandidatesFromText(spaced).map { it.amount.toString() }

        assertTrue(
            "no candidate may be a piece of the number itself, got " + amounts.joinToString("; "),
            amounts.none { it.isNotEmpty() && digits.contains(it) },
        )
    }

    /** The joined form was already refused and must stay refused. */
    @Test
    fun joinedMobileNumberIsStillRefusedAsAWhole() {
        val joined = "09123456789"
        val amounts = ReceiptOcrProcessor.extractCandidatesFromText(joined).map { it.amount.toString() }

        assertTrue(
            "the joined number must stay refused, got " + amounts.joinToString("; "),
            amounts.none { it.isNotEmpty() && joined.contains(it) },
        )
    }

    /**
     * The rule is not "refuse anything that looks like a mobile number": a real total on the same receipt
     * is still found, with its unit.
     */
    @Test
    fun realReceiptTotalSurvivesOnTheSameReceiptAsASpacedMobileNumber() {
        val receipt = """
            Store 12
            Mobile: 0912 345 6789
            Total 150,000 Toman
        """.trimIndent()

        val result = processor.processText(receipt)

        assertNotNull("the real total must still be found", result.primaryCandidate)
        assertEquals(150_000L, result.primaryCandidate!!.amount)
        assertEquals(ReceiptOcrProcessor.TOMAN_UNIT_FA, result.primaryCandidate!!.currencyUnit)
        assertFalse(
            "no group of the spaced number may appear as a figure",
            result.allCandidates.any { it.amount == 912L || it.amount == 345L || it.amount == 6789L },
        )
    }

    /**
     * The blast radius: a zero-leading number on one line and a total on the next line together hold
     * eleven digits, yet they are not one phone number, so the total must survive. A rule that carried
     * the chain across lines would delete 450,000 from this receipt.
     */
    @Test
    fun totalOnTheLineAfterAZeroLeadingNumberIsStillFound() {
        val receipt = """
            Store 12
            0912
            Total 450,000 Toman
        """.trimIndent()

        val result = processor.processText(receipt)

        assertNotNull("the total must survive a nearby zero-leading number", result.primaryCandidate)
        assertEquals(450_000L, result.primaryCandidate!!.amount)
        assertTrue(
            "a stray number that is not part of any phone number is kept rather than dropped",
            result.allCandidates.any { it.amount == 912L },
        )
    }

    /**
     * The IBAN shield (`IBAN_REGEX`, into `filteredIbans`) runs before any amount is read. An IBAN written
     * with an internal gap is not the card filter's shape, and without the shield its tail group leaks as a
     * figure. This is the one shape the deleted `isIban` helper covered that has no other direct case; the
     * card, date and reference shields are guarded elsewhere. Falsified by making that replace a no-op and
     * watching this case redden.
     */
    @Test
    fun anIbanIsShieldedSoItsTrailingDigitsNeverBecomeAFigure() {
        val iban = "IR120120000000001234 567890"
        val result = processor.processText("$iban amount 450,000")

        assertTrue(
            "the IBAN has to be named in the shields list, or nothing records that it was handled",
            result.filteredIbans.any { it.replace(" ", "").uppercase() == iban.replace(" ", "") },
        )
        assertFalse(
            "and the group after its gap must never surface as a figure",
            result.allCandidates.any { it.amount == 567890L },
        )
        assertTrue(
            "the control: the receipt's own amount is still read",
            result.allCandidates.any { it.amount == 450000L },
        )
    }

}
