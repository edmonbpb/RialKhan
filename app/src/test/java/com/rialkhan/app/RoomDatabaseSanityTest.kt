package com.rialkhan.app

import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/**
 * JVM Sanity Unit Test for Milestone 1 Room Database and Entity Architecture.
 *
 * Validates entity construction, default values, immutability,
 * DAO method signatures, and verifies that Room's KSP annotation processor
 * successfully generated the concrete database and DAO implementations.
 */
class RoomDatabaseSanityTest {

    @Test
    fun testHistoryItemEntity_constructionAndDefaults() {
        val timestamp = 1727971200000L // 2024-10-03
        val entity = HistoryItemEntity(
            rawAmount = "2500000",
            rialAmount = 2500000L,
            tomanAmount = 250000L,
            tomanWords = "دویست و پنجاه هزار تومان تمام",
            timestamp = timestamp,
            type = "SCAN",
            receiptType = "RECEIPT",
            notes = "رسید خرید سوپرمارکت"
        )

        assertEquals(0L, entity.id)
        assertEquals("2500000", entity.rawAmount)
        assertEquals(2500000L, entity.rialAmount)
        assertEquals(250000L, entity.tomanAmount)
        assertEquals("دویست و پنجاه هزار تومان تمام", entity.tomanWords)
        assertEquals(timestamp, entity.timestamp)
        assertEquals("SCAN", entity.type)
        assertEquals("RECEIPT", entity.receiptType)
        assertEquals("رسید خرید سوپرمارکت", entity.notes)
    }

    @Test
    fun testHistoryItemEntity_optionalFieldsDefaultToNull() {
        val entity = HistoryItemEntity(
            rawAmount = "50000",
            rialAmount = 50000L,
            tomanAmount = 5000L,
            tomanWords = "پنج هزار تومان تمام",
            timestamp = System.currentTimeMillis(),
            type = "MANUAL"
        )

        assertEquals(0L, entity.id)
        assertNull(entity.receiptType)
        assertNull(entity.notes)
    }

    @Test
    fun testChatMessageEntity_constructionAndDefaults() {
        val timestamp = 1727971200000L
        val userMessage = ChatMessageEntity(
            role = "USER",
            messageText = "آیا این رسید مالیات بر ارزش افزوده دارد؟",
            timestamp = timestamp,
            isVoice = false,
            referencedAmount = 1500000L
        )

        assertEquals(0L, userMessage.id)
        assertEquals("USER", userMessage.role)
        assertEquals("آیا این رسید مالیات بر ارزش افزوده دارد؟", userMessage.messageText)
        assertEquals(timestamp, userMessage.timestamp)
        assertFalse(userMessage.isVoice)
        assertEquals(1500000L, userMessage.referencedAmount)
    }

    @Test
    fun testChatMessageEntity_optionalDefaults() {
        val assistantMessage = ChatMessageEntity(
            role = "ASSISTANT",
            messageText = "بله، نرخ مالیات ارزش افزوده ۱۰ درصد محاسبه شده است.",
            timestamp = System.currentTimeMillis()
        )

        assertEquals(0L, assistantMessage.id)
        assertFalse(assistantMessage.isVoice)
        assertNull(assistantMessage.referencedAmount)
    }

    @Test
    fun testAppDatabase_declaresAbstractDaoMethods() {
        val dbClass = AppDatabase::class.java
        val historyDaoMethod: Method? = dbClass.methods.firstOrNull { it.name == "historyDao" }
        val chatDaoMethod: Method? = dbClass.methods.firstOrNull { it.name == "chatDao" }

        assertNotNull("AppDatabase must declare abstract method historyDao()", historyDaoMethod)
        assertEquals(
            "historyDao() must return HistoryDao",
            HistoryDao::class.java,
            historyDaoMethod!!.returnType
        )

        assertNotNull("AppDatabase must declare abstract method chatDao()", chatDaoMethod)
        assertEquals(
            "chatDao() must return ChatDao",
            ChatDao::class.java,
            chatDaoMethod!!.returnType
        )
    }

    @Test
    fun testRoomKspProcessor_generatesAppDatabaseImpl() {
        // Room uses CLASS (binary) retention for @Database and @Entity annotations,
        // so runtime verification confirms successful KSP code generation of concrete Room classes.
        val dbImplClass = Class.forName("com.rialkhan.app.data.local.AppDatabase_Impl")
        assertNotNull("Room KSP must generate AppDatabase_Impl", dbImplClass)
        assertTrue(
            "AppDatabase_Impl must extend AppDatabase",
            AppDatabase::class.java.isAssignableFrom(dbImplClass)
        )

        // Verify that the generated database overrides abstract DAO accessors
        val historyDaoMethod = dbImplClass.getMethod("historyDao")
        assertEquals(HistoryDao::class.java, historyDaoMethod.returnType)

        val chatDaoMethod = dbImplClass.getMethod("chatDao")
        assertEquals(ChatDao::class.java, chatDaoMethod.returnType)
    }

    @Test
    fun testRoomKspProcessor_generatesDaoImplementations() {
        val historyDaoImplClass = Class.forName("com.rialkhan.app.data.local.dao.HistoryDao_Impl")
        assertNotNull("Room KSP must generate HistoryDao_Impl", historyDaoImplClass)
        assertTrue(
            "HistoryDao_Impl must implement HistoryDao",
            HistoryDao::class.java.isAssignableFrom(historyDaoImplClass)
        )

        val chatDaoImplClass = Class.forName("com.rialkhan.app.data.local.dao.ChatDao_Impl")
        assertNotNull("Room KSP must generate ChatDao_Impl", chatDaoImplClass)
        assertTrue(
            "ChatDao_Impl must implement ChatDao",
            ChatDao::class.java.isAssignableFrom(chatDaoImplClass)
        )
    }
}
