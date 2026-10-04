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

    /**
     * تست متدهای کمکی و ارزیابی استاتیک
     */
    @Test
    fun testStaticHelperFunctions() {
        assertTrue(ReceiptOcrProcessor.isCardNumber("6037-9918-1234-5678"))
        assertTrue(ReceiptOcrProcessor.isCardNumber("۶۰۳۷۹۹۱۸۱۲۳۴۵۶۷۸"))
        assertFalse(ReceiptOcrProcessor.isCardNumber("12345678"))

        assertTrue(ReceiptOcrProcessor.isDate("1403/07/12"))
        assertTrue(ReceiptOcrProcessor.isDate("14030712"))
        assertTrue(ReceiptOcrProcessor.isDate("2024/10/03"))
        assertFalse(ReceiptOcrProcessor.isDate("1250000"))

        assertTrue(ReceiptOcrProcessor.isIban("IR120120000000001234567890"))
        assertTrue(ReceiptOcrProcessor.isIban("ir120120000000001234567890"))
        assertFalse(ReceiptOcrProcessor.isIban("IR1234"))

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
        assertFalse(result.allCandidates.any { it.amount == 14030712L })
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
}
