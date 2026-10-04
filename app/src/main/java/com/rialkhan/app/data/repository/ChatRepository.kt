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
