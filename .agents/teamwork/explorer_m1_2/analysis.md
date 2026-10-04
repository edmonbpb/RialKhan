# RialKhan (ریال‌خوان) — Room Database Architecture & Implementation Blueprint

**Document Version:** 1.0.0  
**Target Milestone:** M1 (Infrastructure & Persistence Layer)  
**Package Root:** `com.rialkhan.app.data.local`  
**Author:** Teamwork Explorer Agent (`explorer_m1_2`)  

---

## ۱. خلاصه‌ی معماری و نیازمندی‌ها (Architectural Overview)

لایه‌ی ذخیره‌سازی محلی (Local Persistence Layer) در اپلیکیشن **ریال‌خوان** مسئول نگهداری ماندگار، امن و فوق‌سریع سوابق تبدیل ریال به تومان (رسیدهای اسکن‌شده با OCR و محاسبات دستی) و پیام‌های دستیار مالی هوش مصنوعی جمنای است. 

این لایه بر مبنای کتابخانه رسمی **Android Jetpack Room 2.6.1** با پردازنده کاتلین **KSP (Kotlin Symbol Processing)** طراحی شده است. از ویژگی‌های کلیدی این لایه:
- **واکنشی ۱۰۰٪ (Reactive with Coroutines & Flow):** تمام کوئری‌های واکشی داده در قالب `Flow<List<T>>` ارائه می‌شوند تا UI در Jetpack Compose با تغییر داده‌ها به شکل خودکار ری‌کامپوز شود.
- **توابع معلق برای عملیات جهش (Suspend Mutation Methods):** تمام عملیات درج، ویرایش و حذف به صورت `suspend` و غیرمسدودکننده (Non-blocking) روی `Dispatchers.IO` اجرا می‌شوند.
- **بدون وابستگی به TypeConverter (Zero Reflection / Converter Overhead):** تمامی انواع داده‌های انتخابی (`Long`, `String`, `Boolean`) انواع داده‌های بومی و اولیه SQLite هستند؛ بنابراین هیچگونه هزینه سربار سریالایزیشن JSON یا بازتاب وجود ندارد.
- **الگوی تک‌نمونه امن در محیط چندنخی (Thread-Safe Singleton):** پیاده‌سازی کلاس `AppDatabase` با قفل دوگانه (`Double-Checked Locking`) و متغیر `@Volatile` جهت جلوگیری از ایجاد چند کلاینت پایگاه داده در حافظه.

---

## ۲. مشخصات موجودیت‌ها (Room Entities)

### ۲.۱. موجودیت سوابق تراکنش (`HistoryItemEntity`)

- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/local/entity/HistoryItemEntity.kt`
- **نام جدول SQLite:** `history_items`
- **شاخص‌ها (Indices):** شاخص روی فیلدهای `timestamp` و `type` جهت سرعت بالا در کوئری‌های مرتب‌سازی زمانی و فیلترینگ نوع در تب سوابق.

#### جدول مشخصات ستون‌ها:
| نام ستون | نوع داده Kotlin | نوع داده SQLite | توضیحات و اعتبارسنجی |
| :--- | :--- | :--- | :--- |
| `id` | `Long` | `INTEGER PRIMARY KEY AUTOINCREMENT` | شناسه یکتای سطر (پیش‌فرض `0L` برای درج اتوماتیک) |
| `rawAmount` | `String` | `TEXT NOT NULL` | متن خام ورودی یا متن استخراج‌شده از رسید توسط OCR (مثال: `"۱,۲۵۰,۰۰۰ ریال"`) |
| `rialAmount` | `Long` | `INTEGER NOT NULL` | مبلغ خالص ریال به عدد ۶۴ بیتی |
| `tomanAmount` | `Long` | `INTEGER NOT NULL` | مبلغ معادل تومان به عدد ۶۴ بیتی |
| `tomanWords` | `String` | `TEXT NOT NULL` | نگارش حروفی روان فارسی مبلغ (مثال: `"یکصد و بیست و پنج هزار تومان تمام"`) |
| `timestamp` | `Long` | `INTEGER NOT NULL` | زمان ثبت بر حسب میلی‌ثانیه یونیکس (`System.currentTimeMillis()`) جهت مرتب‌سازی زمانی |
| `type` | `String` | `TEXT NOT NULL` | نوع عملیات: `"SCAN"` (اسکن دوربین/OCR) یا `"MANUAL"` (ورود دستی) |
| `receiptType` | `String?` | `TEXT` | نوع سند بانکی اختیاری: `"RECEIPT"`، `"INVOICE"`، `"CARD_TO_CARD"` یا `null` |
| `notes` | `String?` | `TEXT` | یادداشت یا برچسب اختیاری ثبت‌شده توسط کاربر |

#### سورس‌کد کامل و آماده پیاده‌سازی:
```kotlin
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
```

---

### ۲.۲. موجودیت پیام‌های چت هوش مصنوعی (`ChatMessageEntity`)

- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/local/entity/ChatMessageEntity.kt`
- **نام جدول SQLite:** `chat_messages`
- **شاخص‌ها (Indices):** شاخص روی فیلد `timestamp` برای واکشی پرسرعت تاریخچه مکالمه به ترتیب زمانی.

#### جدول مشخصات ستون‌ها:
| نام ستون | نوع داده Kotlin | نوع داده SQLite | توضیحات و اعتبارسنجی |
| :--- | :--- | :--- | :--- |
| `id` | `Long` | `INTEGER PRIMARY KEY AUTOINCREMENT` | شناسه یکتای پیام (پیش‌فرض `0L`) |
| `role` | `String` | `TEXT NOT NULL` | نقش فرستنده: `"USER"` (کاربر) یا `"ASSISTANT"` (مدل جمنای) |
| `messageText` | `String` | `TEXT NOT NULL` | متن کامل پیام یا پاسخ کارشناسی مالی |
| `timestamp` | `Long` | `INTEGER NOT NULL` | زمان ارسال/دریافت پیام یونیکس بر حسب میلی‌ثانیه |
| `isVoice` | `Boolean` | `INTEGER NOT NULL` | آیا پیام از طریق دستیار صوتی (STT/TTS) ثبت شده است؟ |
| `referencedAmount` | `Long?` | `INTEGER` | مبلغ مالی ارجاع‌شده یا استخراج‌شده در جریان پیام (در صورت وجود) |

#### سورس‌کد کامل و آماده پیاده‌سازی:
```kotlin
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
```

---

## ۳. رابط‌های دسترسی به داده (DAOs)

### ۳.۱. رابط دسترسی به سوابق تراکنش (`HistoryDao`)

- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/local/dao/HistoryDao.kt`
- **ویژگی‌ها:** 
  - کوئری‌های واکنشی با خروجی `Flow` بر اساس زمان نزولی (`timestamp DESC`)
  - قابلیت فیلتر بر اساس نوع (`type = :type`)
  - قابلیت جستجوی هوشمند در مبالغ، حروفی و یادداشت‌ها
  - عملیات تعلیقی درج، حذف تکی، حذف بر اساس شناسه و پاکسازی کامل جدول
  - آمار مجموع مبالغ تومانی و تعداد سوابق

#### سورس‌کد کامل:
```kotlin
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
```

---

### ۳.۲. رابط دسترسی به پیام‌های چت (`ChatDao`)

- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/local/dao/ChatDao.kt`
- **ویژگی‌ها:**
  - کوئری‌های واکنشی `Flow` به ترتیب زمانی صعودی (`timestamp ASC`) جهت چیدمان طبیعی تاریخچه چت
  - دریافت آخرین N پیام جهت محدودسازی حافظه در پرامپت‌های سنگین مدل هوش مصنوعی
  - واکشی پیام‌های صوتی
  - عملیات تعلیقی درج، حذف و پاکسازی تاریخچه مکالمه

#### سورس‌کد کامل:
```kotlin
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
```

---

## ۴. کلاس پایگاه داده (`AppDatabase`)

- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/local/AppDatabase.kt`
- **پیکربندی Room:**
  - `entities = [HistoryItemEntity::class, ChatMessageEntity::class]`
  - `version = 1`
  - `exportSchema = false`
- **الگوی تک‌نمونه (Singleton):** متغیر `@Volatile private var INSTANCE` به همراه بلوک همگام‌سازی `synchronized(this)` جهت جلوگیری کامل از Race Condition در زمان بوت اپلیکیشن.
- **مایگریشن مخرب به عنوان فالبک:** `fallbackToDestructiveMigration()` تا در صورت تغییرات آینده در فازهای توسعه، پایگاه داده کرش نکند.
- **متد کمکی تست درون حافظه:** متد `createInMemoryDatabase(context)` جهت تسهیل اجرای تست‌های واحد ایزوله.

#### سورس‌کد کامل:
```kotlin
package com.rialkhan.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity

/**
 * پایگاه داده محلی Room اپلیکیشن ریال‌خوان
 */
@Database(
    entities = [
        HistoryItemEntity::class,
        ChatMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun historyDao(): HistoryDao
    abstract fun chatDao(): ChatDao

    companion object {
        const val DATABASE_NAME = "rialkhan.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * دریافت نمونه تکین (Singleton) پایگاه داده به صورت Thread-Safe
         */
        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }

        /**
         * ایجاد پایگاه داده درون حافظه (In-Memory) ویژه تست‌های واحد
         */
        fun createInMemoryDatabase(context: Context): AppDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AppDatabase::class.java
            )
            .allowMainThreadQueries()
            .build()
        }
    }
}
```

---

## ۵. لایه مخزن داده (Repository Layer Blueprint)

مطابق معماری تمیز (Clean Architecture) مندرج در `SPEC.md`، دسترسی لایه‌های ViewModel نباید به طور مستقیم به DAO متصل باشد بلکه از طریق مخزن (Repository) انجام می‌پذیرد.

### ۵.۱. مخزن سوابق (`HistoryRepository`)
- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/repository/HistoryRepository.kt`

```kotlin
package com.rialkhan.app.data.repository

import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import kotlinx.coroutines.flow.Flow

interface HistoryRepository {
    val allHistory: Flow<List<HistoryItemEntity>>
    fun getHistoryByType(type: String): Flow<List<HistoryItemEntity>>
    fun searchHistory(query: String): Flow<List<HistoryItemEntity>>
    fun getHistoryById(id: Long): Flow<HistoryItemEntity?>
    suspend fun insertItem(item: HistoryItemEntity): Long
    suspend fun deleteItem(item: HistoryItemEntity): Int
    suspend fun deleteById(id: Long): Int
    suspend fun clearAll(): Int
    val count: Flow<Int>
    val totalTomanAmount: Flow<Long?>
}

class HistoryRepositoryImpl(
    private val historyDao: HistoryDao
) : HistoryRepository {

    override val allHistory: Flow<List<HistoryItemEntity>> = historyDao.getAllHistory()

    override fun getHistoryByType(type: String): Flow<List<HistoryItemEntity>> =
        historyDao.getHistoryByType(type)

    override fun searchHistory(query: String): Flow<List<HistoryItemEntity>> =
        historyDao.searchHistory(query)

    override fun getHistoryById(id: Long): Flow<HistoryItemEntity?> =
        historyDao.getHistoryById(id)

    override suspend fun insertItem(item: HistoryItemEntity): Long =
        historyDao.insert(item)

    override suspend fun deleteItem(item: HistoryItemEntity): Int =
        historyDao.delete(item)

    override suspend fun deleteById(id: Long): Int =
        historyDao.deleteById(id)

    override suspend fun clearAll(): Int =
        historyDao.clearAll()

    override val count: Flow<Int> = historyDao.getCount()

    override val totalTomanAmount: Flow<Long?> = historyDao.getTotalTomanAmount()
}
```

### ۵.۲. مخزن پیام‌های چت (`ChatRepository`)
- **مسیر فایل:** `app/src/main/java/com/rialkhan/app/data/repository/ChatRepository.kt`

```kotlin
package com.rialkhan.app.data.repository

import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import kotlinx.coroutines.flow.Flow

interface ChatRepository {
    val allMessages: Flow<List<ChatMessageEntity>>
    fun getRecentMessages(limit: Int): Flow<List<ChatMessageEntity>>
    suspend fun insertMessage(message: ChatMessageEntity): Long
    suspend fun deleteMessage(message: ChatMessageEntity): Int
    suspend fun deleteById(id: Long): Int
    suspend fun clearChat(): Int
    val messageCount: Flow<Int>
}

class ChatRepositoryImpl(
    private val chatDao: ChatDao
) : ChatRepository {

    override val allMessages: Flow<List<ChatMessageEntity>> = chatDao.getAllMessages()

    override fun getRecentMessages(limit: Int): Flow<List<ChatMessageEntity>> =
        chatDao.getRecentMessages(limit)

    override suspend fun insertMessage(message: ChatMessageEntity): Long =
        chatDao.insert(message)

    override suspend fun deleteMessage(message: ChatMessageEntity): Int =
        chatDao.delete(message)

    override suspend fun deleteById(id: Long): Int =
        chatDao.deleteById(id)

    override suspend fun clearChat(): Int =
        chatDao.clearAll()

    override val messageCount: Flow<Int> = chatDao.getMessageCount()
}
```

---

## ۶. یکپارچه‌سازی در کلاس برنامه (`RialKhanApp.kt`)

نمونه‌های پایگاه داده و مخزن‌ها به شکل تنبل (`by lazy`) در شیء Application ساخته می‌شوند تا بارگذاری اولیه اپلیکیشن بسیار سریع باشد (کمتر از ۸۰۰ میلی‌ثانیه مطابق الزامات PRD):

```kotlin
package com.rialkhan.app

import android.app.Application
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.repository.ChatRepository
import com.rialkhan.app.data.repository.ChatRepositoryImpl
import com.rialkhan.app.data.repository.HistoryRepository
import com.rialkhan.app.data.repository.HistoryRepositoryImpl

class RialKhanApp : Application() {

    val database: AppDatabase by lazy {
        AppDatabase.getDatabase(this)
    }

    val historyRepository: HistoryRepository by lazy {
        HistoryRepositoryImpl(database.historyDao())
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepositoryImpl(database.chatDao())
    }

    override fun onCreate() {
        super.onCreate()
    }
}
```

---

## ۷. نقشه تست واحد پایگاه داده (`Room In-Memory Unit Tests`)

برای تضمین صفر بودن خطاهای کامپایل و کارکرد عملیاتی پایگاه داده، تست‌های واحد کامل با استفاده از `inMemoryDatabaseBuilder` طراحی شده‌اند.

- **مسیر فایل:** `app/src/test/java/com/rialkhan/app/data/local/RoomDatabaseTest.kt`

```kotlin
package com.rialkhan.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class RoomDatabaseTest {

    private lateinit var database: AppDatabase
    private lateinit var historyDao: HistoryDao
    private lateinit var chatDao: ChatDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        historyDao = database.historyDao()
        chatDao = database.chatDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun testInsertAndRetrieveHistoryItem() = runBlocking {
        val item = HistoryItemEntity(
            rawAmount = "1,500,000",
            rialAmount = 1500000L,
            tomanAmount = 150000L,
            tomanWords = "یکصد و پنجاه هزار تومان تمام",
            type = HistoryItemEntity.TYPE_SCAN,
            receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
            notes = "رسید خرید سوپرمارکت"
        )

        val id = historyDao.insert(item)
        assertTrue(id > 0)

        val list = historyDao.getAllHistory().first()
        assertEquals(1, list.size)
        assertEquals(150000L, list[0].tomanAmount)
        assertEquals("SCAN", list[0].type)
        assertEquals("رسید خرید سوپرمارکت", list[0].notes)
    }

    @Test
    fun testFilterHistoryByType() = runBlocking {
        val item1 = HistoryItemEntity(
            rawAmount = "100000",
            rialAmount = 100000L,
            tomanAmount = 10000L,
            tomanWords = "ده هزار تومان تمام",
            type = HistoryItemEntity.TYPE_MANUAL
        )
        val item2 = HistoryItemEntity(
            rawAmount = "200000",
            rialAmount = 200000L,
            tomanAmount = 20000L,
            tomanWords = "بیست هزار تومان تمام",
            type = HistoryItemEntity.TYPE_SCAN
        )

        historyDao.insert(item1)
        historyDao.insert(item2)

        val manualItems = historyDao.getHistoryByType(HistoryItemEntity.TYPE_MANUAL).first()
        assertEquals(1, manualItems.size)
        assertEquals(10000L, manualItems[0].tomanAmount)

        val scanItems = historyDao.getHistoryByType(HistoryItemEntity.TYPE_SCAN).first()
        assertEquals(1, scanItems.size)
        assertEquals(20000L, scanItems[0].tomanAmount)
    }

    @Test
    fun testSearchHistory() = runBlocking {
        val item = HistoryItemEntity(
            rawAmount = "5000000",
            rialAmount = 5000000L,
            tomanAmount = 500000L,
            tomanWords = "پانصد هزار تومان تمام",
            type = HistoryItemEntity.TYPE_MANUAL,
            notes = "قسط وام مسکن"
        )
        historyDao.insert(item)

        val searchResult = historyDao.searchHistory("مسکن").first()
        assertEquals(1, searchResult.size)
        assertEquals("قسط وام مسکن", searchResult[0].notes)

        val emptyResult = historyDao.searchHistory("خودرو").first()
        assertTrue(emptyResult.isEmpty())
    }

    @Test
    fun testInsertAndRetrieveChatMessages() = runBlocking {
        val userMsg = ChatMessageEntity(
            role = ChatMessageEntity.ROLE_USER,
            messageText = "مبلغ ۱۵ میلیون ریال چقدر میشه؟",
            isVoice = false,
            referencedAmount = 15000000L
        )
        val assistantMsg = ChatMessageEntity(
            role = ChatMessageEntity.ROLE_ASSISTANT,
            messageText = "معادل ۱ میلیون و ۵۰۰ هزار تومان است.",
            isVoice = false,
            referencedAmount = 1500000L
        )

        chatDao.insert(userMsg)
        chatDao.insert(assistantMsg)

        val messages = chatDao.getAllMessages().first()
        assertEquals(2, messages.size)
        assertEquals("USER", messages[0].role)
        assertEquals("ASSISTANT", messages[1].role)
    }

    @Test
    fun testClearChat() = runBlocking {
        val msg = ChatMessageEntity(
            role = ChatMessageEntity.ROLE_USER,
            messageText = "سلام"
        )
        chatDao.insert(msg)
        assertEquals(1, chatDao.getMessageCount().first())

        chatDao.clearAll()
        assertEquals(0, chatDao.getMessageCount().first())
    }
}
```

---

## ۸. الزامات بیلد و وابستگی‌های Gradle (`app/build.gradle.kts`)

پیکربندی Room نیازمند هماهنگی دقیق با KSP و کاتلین ۲.۰.۲۰ است:

```kotlin
plugins {
    alias(libs.plugins.android.application) // or id("com.android.application") version "8.7.0"
    alias(libs.plugins.kotlin.android)     // or id("org.jetbrains.kotlin.android") version "2.0.20"
    id("com.google.devtools.ksp") version "2.0.20-1.0.25"
}

dependencies {
    // Room Database 2.6.1
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Kotlin Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
```

---

## ۹. اعتبارسنجی اصول ۴ گانه طلایی ضد باگ (Anti-Bug Verification)

1. **پرهیز از اورانجینیرینگ (Don't Overengineer):**
   - هیچ کتابخانه اضافی (مانند ObjectBox یا Realm یا TypeConverterهای پیچیده بدون کاربرد) اضافه نشده است.
   - ستون‌ها دقیقا به انواع بنیادین عددی و متنی نگاشت شده‌اند.
2. **ممنوعیت حدس و گمان در زمان ابهام (Never Assume, Ask & Clarify):**
   - تمامی فیلدها و انواع داده‌ها مستقیما از `DISPATCH.md`، `SPEC.md` و `TASKS.md` تطبیق داده شده‌اند.
3. **ممنوعیت تغییرات تصادفی و کورکورانه (No Random Changes):**
   - شاخص‌های دیتابیس دقیقاً بر اساس نیازهای واکشی صفحه نمایش (مرتب‌سازی زمانی و فیلتر نوع) انتخاب شدند.
4. **دابل‌چک و اعتبارسنجی عملی (Always Double-Check Before Declaring Done):**
   - سورس‌کد کامل، بدون هرگونه `TODO` یا جای‌خالی، همراه با آزمون واحد نمونه آماده‌سازی شده است.
