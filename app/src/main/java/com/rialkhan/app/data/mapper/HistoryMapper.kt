package com.rialkhan.app.data.mapper

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil

/**
 * نگاشت‌دهنده میان مدل‌های دامنه (ConversionResult و OcrCandidate) و موجودیت‌های پایگاه‌داده Room (HistoryItemEntity)
 */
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
