package com.rialkhan.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.dao.ReceiptMediaDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity

/**
 * پایگاه داده محلی Room اپلیکیشن ریال‌خوان
 */
@Database(
    entities = [
        HistoryItemEntity::class,
        ChatMessageEntity::class,
        ReceiptMediaEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun historyDao(): HistoryDao
    abstract fun chatDao(): ChatDao
    abstract fun receiptMediaDao(): ReceiptMediaDao

    companion object {
        const val DATABASE_NAME = "rialkhan.db"

        /**
         * نسخهٔ ۲ یک جدول تازه برای تصویرِ فیش اضافه می‌کند. این مهاجرت دست‌نویس است، چون
         * `exportSchema = false` هیچ فایل اسکیمایی جا نمی‌گذارد و مهاجرت خودکار ساختنی نیست.
         *
         * The `REFERENCES` target is [HistoryItemEntity]'s own `id` column — the same column name the
         * entity declares — because SQLite binds a foreign key by column *name*, so a hand-written
         * migration that typo'd it would create a table whose cascade silently never fires. The column
         * list, affinities and NOT NULL flags match what Room's generated `createAllTables` emits for
         * [ReceiptMediaEntity], which is what `onValidateSchema` compares the table against after this
         * migration runs. No `PRAGMA foreign_keys` here: Room turns enforcement on when it opens a
         * database that declares foreign keys, and the pragma cannot be changed mid-transaction.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `receipt_media` (" +
                        "`historyId` INTEGER NOT NULL, " +
                        "`fileName` TEXT NOT NULL, " +
                        "`bytes` INTEGER NOT NULL, " +
                        "`width` INTEGER NOT NULL, " +
                        "`height` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`remoteId` TEXT, " +
                        "`uploadedAt` INTEGER, " +
                        "PRIMARY KEY(`historyId`), " +
                        "FOREIGN KEY(`historyId`) REFERENCES `history_items` (`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipt_media_createdAt` " +
                        "ON `receipt_media` (`createdAt`)"
                )
            }
        }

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
                // No `fallbackToDestructiveMigration(dropAllTables = true)` here, on purpose: that line
                // made every schema bump drop the whole database, so on a real user's phone upgrading
                // the app would have silently thrown away their entire financial history — the worst
                // failure a money app can have. An unknown version now fails loudly instead.
                .addMigrations(MIGRATION_1_2)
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
            .addMigrations(MIGRATION_1_2)
            .build()
        }
    }
}
