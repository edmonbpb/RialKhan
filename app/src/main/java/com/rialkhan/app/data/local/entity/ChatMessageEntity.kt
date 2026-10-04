package com.rialkhan.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * موجودیت پیام‌های گفتگو با دستیار مالی هوش مصنوعی جمنای
 */
@Entity(
    tableName = "chat_messages",
    indices = [
        Index(value = ["timestamp"])
    ]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "role")
    val role: String, // "USER", "ASSISTANT"

    @ColumnInfo(name = "messageText")
    val messageText: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "isVoice")
    val isVoice: Boolean = false,

    @ColumnInfo(name = "referencedAmount")
    val referencedAmount: Long? = null
) {
    companion object {
        const val ROLE_USER = "USER"
        const val ROLE_ASSISTANT = "ASSISTANT"
    }
}
