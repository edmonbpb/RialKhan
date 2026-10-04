package com.rialkhan.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * موجودیت سوابق تراکنش‌ها و تبدیل‌های مالی ریال به تومان
 */
@Entity(
    tableName = "history_items",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["type"])
    ]
)
data class HistoryItemEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "rawAmount")
    val rawAmount: String,

    @ColumnInfo(name = "rialAmount")
    val rialAmount: Long,

    @ColumnInfo(name = "tomanAmount")
    val tomanAmount: Long,

    @ColumnInfo(name = "tomanWords")
    val tomanWords: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "type")
    val type: String, // "SCAN", "MANUAL"

    @ColumnInfo(name = "receiptType")
    val receiptType: String? = null, // "RECEIPT", "INVOICE", "CARD_TO_CARD"

    @ColumnInfo(name = "notes")
    val notes: String? = null
) {
    companion object {
        const val TYPE_SCAN = "SCAN"
        const val TYPE_MANUAL = "MANUAL"

        const val RECEIPT_TYPE_RECEIPT = "RECEIPT"
        const val RECEIPT_TYPE_INVOICE = "INVOICE"
        const val RECEIPT_TYPE_CARD_TO_CARD = "CARD_TO_CARD"
    }
}
