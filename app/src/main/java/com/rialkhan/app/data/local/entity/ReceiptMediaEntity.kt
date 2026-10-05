package com.rialkhan.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * موجودیت تصویر فیشِ نگه‌داشته‌شده کنار هر ردیف تاریخچه
 *
 * Only the small JPEG the vision pipeline already made is kept, and only while its own history row
 * lives — the cascade below is what stops a deleted receipt from keeping its picture forever.
 */
@Entity(
    tableName = "receipt_media",
    foreignKeys = [
        ForeignKey(
            entity = HistoryItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["historyId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["createdAt"])
    ]
)
data class ReceiptMediaEntity(
    /** The owning history row's id — not generated, and it is also the number in the file name. */
    @PrimaryKey(autoGenerate = false)
    @ColumnInfo(name = "historyId")
    val historyId: Long,

    @ColumnInfo(name = "fileName")
    val fileName: String,

    @ColumnInfo(name = "bytes")
    val bytes: Long,

    @ColumnInfo(name = "width")
    val width: Int,

    @ColumnInfo(name = "height")
    val height: Int,

    @ColumnInfo(name = "createdAt")
    val createdAt: Long = System.currentTimeMillis(),

    /** Drive file id, filled by the backup lane. Null means this picture has never been sent. */
    @ColumnInfo(name = "remoteId")
    val remoteId: String? = null,

    @ColumnInfo(name = "uploadedAt")
    val uploadedAt: Long? = null
) {
    companion object {
        /**
         * The one naming rule both this lane and the Drive lane use; the id inside it is the only
         * thing tying a loose file back to a history row.
         */
        fun fileNameFor(historyId: Long): String = "receipt_$historyId.jpg"

        /** The inverse of [fileNameFor], or null for a name this store never wrote. */
        fun parseHistoryId(fileName: String): Long? {
            if (!fileName.startsWith("receipt_") || !fileName.endsWith(".jpg")) return null
            val middle = fileName.removePrefix("receipt_").removeSuffix(".jpg")
            return middle.toLongOrNull()?.takeIf { it > 0L && it.toString() == middle }
        }
    }
}
