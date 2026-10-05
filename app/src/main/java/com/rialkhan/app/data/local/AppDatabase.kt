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
                .fallbackToDestructiveMigration(dropAllTables = true)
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
