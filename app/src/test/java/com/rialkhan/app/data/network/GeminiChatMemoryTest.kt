package com.rialkhan.app.data.network

import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.ui.viewmodel.CHAT_ERROR_PREFIX_FA
import com.rialkhan.app.ui.viewmodel.chatTurnsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-12 — PRD.md §4.3 promises «چت متنی عمیق», and until now every send was
 * `contents = listOf(one message)`: the model answered each tap as if it had never seen the user,
 * while the rows needed for context sat in Room with a query (`ChatDao.getRecentMessages`) nobody
 * called. This covers the two Android-free halves of the fix — [chatTurnsOf] deciding what may be
 * remembered, [assembleConversationContents] deciding what goes on the wire — without a network, a
 * database or Robolectric. Rows are handed in oldest-first, which is what `sendChatMessage` produces
 * by reversing the DAO's newest-first answer.
 */
class GeminiChatMemoryTest {

    // ================================================================
    // The cap: ten remembered messages, newest first out of the store.
    // ================================================================
    @Test
    fun onlyTheNewestTenStoredTurnsAreReplayed() {
        val contents = assembleConversationContents(chatTurnsOf(thirtyTurnChat()), CURRENT)

        val remembered = contents.texts().dropLast(1)

        assertEquals(
            "the ten newest rows, oldest first, then the message being sent now",
            (20 until 30).map { "row-$it" } + CURRENT,
            contents.texts(),
        )
        assertEquals(CHAT_HISTORY_MESSAGE_CAP, remembered.size)
        assertFalse(
            "a remembered turn older than the cap must not ride along: $remembered",
            remembered.any { it == "row-19" },
        )
    }

    @Test
    fun rememberedTurnsAlternateUserModelAndTheSendEndsOnUser() {
        val contents = assembleConversationContents(chatTurnsOf(thirtyTurnChat()), CURRENT)

        val roles = contents.map { it.role }

        assertEquals(
            listOf(
                GEMINI_ROLE_USER, GEMINI_ROLE_MODEL,
                GEMINI_ROLE_USER, GEMINI_ROLE_MODEL,
                GEMINI_ROLE_USER, GEMINI_ROLE_MODEL,
                GEMINI_ROLE_USER, GEMINI_ROLE_MODEL,
                GEMINI_ROLE_USER, GEMINI_ROLE_MODEL,
                GEMINI_ROLE_USER,
            ),
            roles,
        )
        assertEquals(
            "every role sent must be one the endpoint recognises",
            GEMINI_ROLE_MODEL,
            roles[1],
        )
        assertEquals(GEMINI_ROLE_USER, contents.last().role)
        assertTrue(roles.zipWithNext().none { (left, right) -> left == right })
    }

    // ================================================================
    // Honesty: a row the model never said is not conversation memory.
    // ================================================================
    @Test
    fun anAssistantRowHoldingOurOwnErrorIsNeverReplayedAsAModelTurn() {
        // T-19 — failures are stored under ROLE_ASSISTANT as "⚠️ خطا: …". Replaying one would tell
        // the model that it had already said our own error wording, and it would start saying it back.
        val rows = listOf(
            row(1, ChatMessageEntity.ROLE_USER, "first question"),
            row(2, ChatMessageEntity.ROLE_ASSISTANT, CHAT_ERROR_PREFIX_FA + "google refused"),
            row(3, ChatMessageEntity.ROLE_USER, "second question"),
            row(4, ChatMessageEntity.ROLE_ASSISTANT, "second answer"),
        )
        val contents = assembleConversationContents(chatTurnsOf(rows), CURRENT)

        assertFalse(
            "an error row must never reach the model: ${contents.texts()}",
            contents.texts().any { it.contains(CHAT_ERROR_PREFIX_FA) || it.contains("google refused") },
        )
        assertEquals(listOf("first question", "second question", "second answer", CURRENT), contents.texts())
    }

    @Test
    fun droppingAnErrorRowMergesTheTwoUserTurnsInsteadOfRepeatingTheRole() {
        // Two surviving user rows sit side by side once the failed reply is gone; the API is asked
        // for an alternating transcript, so same-role turns merge into one content of several parts
        // rather than producing two consecutive "user" contents. Nothing is thrown away either way.
        val rows = listOf(
            row(1, ChatMessageEntity.ROLE_USER, "question"),
            row(2, ChatMessageEntity.ROLE_ASSISTANT, CHAT_ERROR_PREFIX_FA + "timeout"),
            row(3, ChatMessageEntity.ROLE_USER, "still there"),
        )
        val contents = assembleConversationContents(chatTurnsOf(rows), CURRENT)

        assertEquals(
            "no turn may end up beside another of the same role: ${contents.map { it.role }}",
            listOf(GEMINI_ROLE_USER),
            contents.map { it.role },
        )
        assertEquals(listOf("question", "still there", CURRENT), contents.texts())
        assertEquals(3, contents.single().parts.size)
    }

    @Test
    fun rowsWithAnUnknownRoleOrBlankTextAreSkipped() {
        val rows = listOf(
            row(1, ChatMessageEntity.ROLE_USER, "kept"),
            row(2, "SYSTEM", "a role this app does not answer with"),
            row(3, "user", "lower-case is not a stored role either"),
            row(4, ChatMessageEntity.ROLE_ASSISTANT, "   "),
        )

        assertEquals(
            listOf(GeminiHistoryTurn(GEMINI_ROLE_USER, "kept")),
            chatTurnsOf(rows),
        )
    }

    // ================================================================
    // Payload size: never fail a request because the chat got long.
    // ================================================================
    @Test
    fun aHistoryPastTheCharacterBudgetKeepsTheNewestTurnsAndNeverEmpties() {
        val longTurns = (1..CHAT_HISTORY_MESSAGE_CAP).map { index ->
            GeminiHistoryTurn(
                role = if (index % 2 == 0) GEMINI_ROLE_MODEL else GEMINI_ROLE_USER,
                text = "turn-$index".padEnd(3_000, 'x'),
            )
        }

        val trimmed = trimConversationHistory(longTurns)

        assertTrue("the newest turn always survives", trimmed.isNotEmpty())
        assertTrue("trimming past the cap is the point", trimmed.size < CHAT_HISTORY_MESSAGE_CAP)
        assertEquals(longTurns.last(), trimmed.last())
        assertTrue(
            "the remembered text must fit the budget: ${trimmed.sumOf { it.text.length }}",
            trimmed.sumOf { it.text.length } <= CHAT_HISTORY_CHAR_BUDGET,
        )
        assertEquals(
            "the send itself is never trimmed away",
            CURRENT,
            assembleConversationContents(trimmed, CURRENT).texts().last(),
        )
    }

    @Test
    fun aTurnThatBustsTheBudgetOnItsOwnIsStillSentRatherThanDropped() {
        val oversized = GeminiHistoryTurn(GEMINI_ROLE_MODEL, "y".repeat(CHAT_HISTORY_CHAR_BUDGET * 2))

        assertEquals(listOf(oversized), trimConversationHistory(listOf(oversized)))
    }

    // ================================================================
    // What the fix must not have changed: a stateless send stays one content.
    // ================================================================
    @Test
    fun aSendWithNoHistoryIsStillExactlyOneUserContentWithImageFirst() {
        val contents = assembleConversationContents(
            history = emptyList(),
            prompt = "read this receipt",
            imageBase64 = "aW1hZ2U=",
            imageMimeType = "image/png",
        )

        assertEquals(1, contents.size)
        assertEquals(GEMINI_ROLE_USER, contents.single().role)
        val inline = contents.single().parts.first() as GeminiPart.InlineDataPart
        assertEquals("image/png", inline.inlineData.mimeType)
        assertEquals("aW1hZ2U=", inline.inlineData.base64Data)
        assertEquals("read this receipt", contents.texts().single())
    }

    @Test
    fun theModelRoleIsNotSpelledTheWayTheDatabaseStoresIt() {
        // "ASSISTANT" is this app's column value, "model" is the endpoint's role; swapping them is a
        // request the API answers with a refusal, so the mapping is asserted once, on purpose.
        assertEquals("model", GEMINI_ROLE_MODEL)
        assertEquals("user", GEMINI_ROLE_USER)
        val stored = chatTurnsOf(listOf(row(1, ChatMessageEntity.ROLE_ASSISTANT, "an answer")))

        assertEquals(listOf(GEMINI_ROLE_MODEL), stored.map { it.role })
    }

    private fun thirtyTurnChat(): List<ChatMessageEntity> = (0 until 30).map { index ->
        row(
            id = index.toLong(),
            role = if (index % 2 == 0) ChatMessageEntity.ROLE_USER else ChatMessageEntity.ROLE_ASSISTANT,
            messageText = "row-$index",
        )
    }

    private fun row(id: Long, role: String, messageText: String): ChatMessageEntity = ChatMessageEntity(
        id = id,
        role = role,
        messageText = messageText,
        timestamp = 1_700_000_000_000L + id,
    )

    /** Every text the assembled request would send, in the order the model reads them. */
    private fun List<GeminiContent>.texts(): List<String> = flatMap { content ->
        content.parts.filterIsInstance<GeminiPart.TextPart>().map { it.text }
    }

    private companion object {
        private const val CURRENT = "the message being sent now"
    }
}
