package com.rialkhan.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiptMediaDao {

    /**
     * واکشی همهٔ تصویرها به ترتیب جدیدترین به قدیمی‌ترین
     */
    @Query("SELECT * FROM receipt_media ORDER BY createdAt DESC, historyId DESC")
    fun getAll(): Flow<List<ReceiptMediaEntity>>

    /**
     * دریافت تصویرِ یک سابقه بر اساس شناسه، به صورت واکنشی
     */
    @Query("SELECT * FROM receipt_media WHERE historyId = :historyId LIMIT 1")
    fun getById(historyId: Long): Flow<ReceiptMediaEntity?>

    /**
     * دریافت تصویرِ یک سابقه بر اساس شناسه؛ برای مسیرهایی که پیش از نوشتن باید وضعیت فعلی را بدانند
     */
    @Query("SELECT * FROM receipt_media WHERE historyId = :historyId LIMIT 1")
    suspend fun getByIdSync(historyId: Long): ReceiptMediaEntity?

    /**
     * صفِ ارسال به Drive: هر ردیفی که remoteId ندارد هنوز ارسال نشده است
     */
    @Query("SELECT * FROM receipt_media WHERE remoteId IS NULL ORDER BY createdAt ASC, historyId ASC")
    fun getUnsynced(): Flow<List<ReceiptMediaEntity>>

    /**
     * واکشی دسته‌ای تصویرها بر اساس شناسهٔ سابقه
     */
    @Query("SELECT * FROM receipt_media WHERE historyId IN (:ids)")
    suspend fun getByIdListSync(ids: List<Long>): List<ReceiptMediaEntity>

    /**
     * درج یا جایگزینی تصویرِ یک سابقه (کل، شناسهٔ تاریخچه است)
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ReceiptMediaEntity): Long

    /**
     * حذف ردیفِ تصویرِ یک سابقه؛ فایل را این تابع پاک نمی‌کند، ReceiptMediaStore پاک می‌کند
     */
    @Query("DELETE FROM receipt_media WHERE historyId = :historyId")
    suspend fun deleteByHistoryId(historyId: Long): Int

    /**
     * پاکسازی تمام ردیف‌های جدول تصویر
     */
    @Query("DELETE FROM receipt_media")
    suspend fun clearAll(): Int

    /**
     * شمارش تعداد کل تصویرهای نگه‌داشته‌شده
     */
    @Query("SELECT COUNT(*) FROM receipt_media")
    fun totalCount(): Flow<Int>

    /**
     * مجموع حجمِ تصویرها به بایت، برای نمایش در تنظیمات
     */
    @Query("SELECT SUM(bytes) FROM receipt_media")
    fun totalBytes(): Flow<Long?>
}
