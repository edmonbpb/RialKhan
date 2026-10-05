package com.rialkhan.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {

    /**
     * واکشی تمام پیام‌های گفتگو به ترتیب زمان (از گذشته به حال)
     */
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
    fun getAllMessages(): Flow<List<ChatMessageEntity>>

    /**
     * دریافت N پیام اخیر چت به ترتیب نزولی (کاربرد در تاریخچه زمینه جمنای)
     *
     * T-12 — this query existed but was never called, so every send was stateless. It is read by
     * `MainViewModel.sendChatMessage` before the new message is stored, oldest-first after the
     * reversal there, and capped by `CHAT_HISTORY_MESSAGE_CAP`.
     */
    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentMessages(limit: Int): Flow<List<ChatMessageEntity>>

    /**
     * واکشی پیام خاص بر اساس شناسه
     */
    @Query("SELECT * FROM chat_messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: Long): ChatMessageEntity?

    /**
     * واکشی پیام‌های صوتی
     */
    @Query("SELECT * FROM chat_messages WHERE isVoice = 1 ORDER BY timestamp ASC")
    fun getVoiceMessages(): Flow<List<ChatMessageEntity>>

    /**
     * درج یک پیام جدید
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity): Long

    /**
     * درج گروهی پیام‌ها
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<ChatMessageEntity>): List<Long>

    /**
     * حذف یک پیام
     */
    @Delete
    suspend fun delete(message: ChatMessageEntity): Int

    /**
     * حذف پیام بر اساس شناسه
     */
    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * پاکسازی کل پیام‌های گفتگو (ریست کردن چت)
     */
    @Query("DELETE FROM chat_messages")
    suspend fun clearAll(): Int

    /**
     * تعداد پیام‌های موجود در چت
     */
    @Query("SELECT COUNT(*) FROM chat_messages")
    fun getMessageCount(): Flow<Int>
}
