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

/**
 * آزمون‌های یکپارچه‌سازی نگاشت‌دهنده تاریخچه و موجودیت‌های Room
 */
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
        assertEquals(conversion.tomanWords, backConversion.tomanWords)
        assertEquals(conversion.formattedToman, backConversion.formattedToman)
        assertEquals(conversion.formattedRial, backConversion.formattedRial)
    }

    @Test
    fun testOcrCandidateToHistoryItemEntity_mapping() {
        val candidate = OcrCandidate(
            amount = 2_500_000L,
            formattedText = "2,500,000",
            confidence = 90,
            label = "مبلغ قابل پرداخت"
        )

        val entity = candidate.toHistoryItemEntity(
            receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT
        )

        assertEquals(0L, entity.id)
        assertEquals(2_500_000L, entity.rialAmount)
        assertEquals(250_000L, entity.tomanAmount)
        assertEquals("دویست و پنجاه هزار تومان تمام", entity.tomanWords)
        assertEquals(HistoryItemEntity.TYPE_SCAN, entity.type)
        assertEquals(HistoryItemEntity.RECEIPT_TYPE_RECEIPT, entity.receiptType)
        assertEquals("مبلغ قابل پرداخت", entity.notes)

        // تبدیل معکوس به نتیجه تبدیل
        val backConversion = entity.toConversionResult()
        assertEquals(2_500_000L, backConversion.rialAmount)
        assertEquals(250_000L, backConversion.tomanAmount)
        assertEquals(0L, backConversion.remainderRial)
        assertEquals("دویست و پنجاه هزار تومان تمام", backConversion.tomanWords)
    }

    @Test
    fun testDirectMapperMethods() {
        val conversion = PersianNumberUtil.convertRialToToman(95L)
        val entity = HistoryMapper.fromConversionResult(
            result = conversion,
            type = HistoryItemEntity.TYPE_MANUAL,
            receiptType = HistoryItemEntity.RECEIPT_TYPE_CARD_TO_CARD,
            notes = "خرد نیم تومان"
        )

        assertEquals(95L, entity.rialAmount)
        assertEquals(9L, entity.tomanAmount)
        assertEquals("نه و نیم تومان (نود و پنج ریال)", entity.tomanWords)
        assertEquals(HistoryItemEntity.RECEIPT_TYPE_CARD_TO_CARD, entity.receiptType)

        val ocrCandidate = OcrCandidate(
            amount = 50_000L,
            formattedText = "50,000",
            confidence = 85,
            label = "خرید"
        )
        val ocrEntity = HistoryMapper.fromOcrCandidate(ocrCandidate)
        assertEquals(50_000L, ocrEntity.rialAmount)
        assertEquals(5_000L, ocrEntity.tomanAmount)
        assertEquals("پنج هزار تومان تمام", ocrEntity.tomanWords)
        assertEquals("خرید", ocrEntity.notes)
    }
}
