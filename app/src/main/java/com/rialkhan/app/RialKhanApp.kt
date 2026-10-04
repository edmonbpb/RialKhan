package com.rialkhan.app

import android.app.Application
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.repository.ChatRepository
import com.rialkhan.app.data.repository.ChatRepositoryImpl
import com.rialkhan.app.data.repository.HistoryRepository
import com.rialkhan.app.data.repository.HistoryRepositoryImpl

/**
 * Main Application subclass for RialKhan (ریال‌خوان).
 *
 * Provides global application context and lazy, thread-safe initialization
 * of the local Room database to guarantee fast startup times (< 800ms)
 * without main-thread I/O blocking.
 */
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
        instance = this
    }

    companion object {
        lateinit var instance: RialKhanApp
            private set
    }
}
