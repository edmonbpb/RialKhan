package com.rialkhan.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {

    /**
     * واکشی تمام سوابق به ترتیب جدیدترین به قدیمی‌ترین
     */
    @Query("SELECT * FROM history_items ORDER BY timestamp DESC")
    fun getAllHistory(): Flow<List<HistoryItemEntity>>

    /**
     * فیلتر سوابق بر اساس نوع ("SCAN" یا "MANUAL")
     */
    @Query("SELECT * FROM history_items WHERE type = :type ORDER BY timestamp DESC")
    fun getHistoryByType(type: String): Flow<List<HistoryItemEntity>>

    /**
     * جستجوی سوابق بر اساس عبارت در متن خام، نگارش حروفی یا یادداشت
     */
    @Query("""
        SELECT * FROM history_items 
        WHERE rawAmount LIKE '%' || :query || '%' 
           OR tomanWords LIKE '%' || :query || '%' 
           OR (notes IS NOT NULL AND notes LIKE '%' || :query || '%')
        ORDER BY timestamp DESC
    """)
    fun searchHistory(query: String): Flow<List<HistoryItemEntity>>

    /**
     * دریافت یک سابقه بر اساس شناسه به صورت واکنشی
     */
    @Query("SELECT * FROM history_items WHERE id = :id LIMIT 1")
    fun getHistoryById(id: Long): Flow<HistoryItemEntity?>

    /**
     * دریافت یک سابقه بر اساس شناسه به صورت مستقیم و همگام
     */
    @Query("SELECT * FROM history_items WHERE id = :id LIMIT 1")
    suspend fun getHistoryItemSync(id: Long): HistoryItemEntity?

    /**
     * واکشی سوابق در بازه زمانی مشخص
     */
    @Query("SELECT * FROM history_items WHERE timestamp BETWEEN :fromTimestamp AND :toTimestamp ORDER BY timestamp DESC")
    fun getHistoryBetweenDates(fromTimestamp: Long, toTimestamp: Long): Flow<List<HistoryItemEntity>>

    /**
     * درج یک سابقه جدید در پایگاه داده
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: HistoryItemEntity): Long

    /**
     * درج دسته‌ای چند سابقه
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HistoryItemEntity>): List<Long>

    /**
     * ویرایش یک سابقه
     */
    @Update
    suspend fun update(item: HistoryItemEntity): Int

    /**
     * حذف یک سابقه
     */
    @Delete
    suspend fun delete(item: HistoryItemEntity): Int

    /**
     * حذف یک سابقه بر اساس شناسه
     */
    @Query("DELETE FROM history_items WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * پاکسازی تمام سوابق جدول
     */
    @Query("DELETE FROM history_items")
    suspend fun clearAll(): Int

    /**
     * شمارش تعداد کل سوابق ثبت‌شده
     */
    @Query("SELECT COUNT(*) FROM history_items")
    fun getCount(): Flow<Int>

    /**
     * محاسبه مجموع مبالغ تومانی ثبت‌شده
     */
    @Query("SELECT SUM(tomanAmount) FROM history_items")
    fun getTotalTomanAmount(): Flow<Long?>
}
