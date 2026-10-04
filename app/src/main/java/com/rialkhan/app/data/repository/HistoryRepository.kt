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
