package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.network.GEMINI_ROLE_MODEL
import com.rialkhan.app.data.network.GEMINI_ROLE_USER
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.ui.screens.chatErrorToShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-19 — what the chat table is allowed to keep about one Gemini reply.
 *
 * A failure used to be inserted as a `ROLE_ASSISTANT` row carrying [CHAT_ERROR_PREFIX_FA], so the
 * memory built in T-12 replayed our own error wording to the model as something Google had already
 * said, and the chat list showed a complaint inside the assistant's own bubble. The fix moved the
 * failure to the banner ([MainViewModel.chatError]) and made [chatRowsToPersistFor] the single place
 * that decides what is written down. Both halves are Android-free, so this pins them without a
 * device, a ViewModel, a database or Robolectric.
 *
 * Fixture messages are Latin-script on purpose: only [CHAT_ERROR_PREFIX_FA] holds real Persian, and
 * the last test below checks that its script did not get mangled, because the legacy filter matches
 * on that exact string.
 */
class ChatErrorBannerNotHistoryTest {

    // ================================================================
    // The failure: persisted nothing.
    // ================================================================
    @Test
    fun aFailedReplyPersistsNoChatRowAtAll() {
        val rows = chatRowsToPersistFor(GeminiResult.Error(GOOGLE_REFUSED))

        assertTrue("a failure must write nothing to the chat table, got $rows", rows.isEmpty())
    }

    @Test
    fun everyFailureShapeTheClientReportsWritesNothing() {
        // The shapes `GeminiClient.interpret` actually returns: no key configured, a refused call,
        // and the sanction block that comes with its own flag. None of them may become history.
        val failures = listOf(
            GeminiResult.Error(NO_KEY),
            GeminiResult.Error(GOOGLE_REFUSED),
            GeminiResult.Error(errorMessage = SANCTION_BLOCKED, isSanctionBlocked = true),
        )

        failures.forEach { failure ->
            assertEquals(
                "a failure must not produce a row: $failure",
                emptyList<ChatMessageEntity>(),
                chatRowsToPersistFor(failure),
            )
        }
    }

    // ================================================================
    // The answer: still stored, unchanged.
    // ================================================================
    @Test
    fun aSuccessfulReplyIsStillStoredAsOneAssistantRow() {
        val rows = chatRowsToPersistFor(
            GeminiResult.Success(text = ANSWER, usageTokens = 120, modelUsed = "gemini-2.5-flash"),
        )

        assertEquals(1, rows.size)
        assertEquals(ChatMessageEntity.ROLE_ASSISTANT, rows.single().role)
        assertEquals(ANSWER, rows.single().messageText)
    }

    @Test
    fun nothingThatIsPersistedEverNeedsTheErrorFilter() {
        // The invariant joining the two halves: rows written from now on carry the marker never, so
        // [chatTurnsOf]'s refusal rule is only ever reached by data an older build left behind.
        val persisted = chatRowsToPersistFor(GeminiResult.Success(text = ANSWER)) +
            chatRowsToPersistFor(GeminiResult.Error(GOOGLE_REFUSED))

        assertTrue("the answer itself must still be stored", persisted.isNotEmpty())
        assertFalse(
            "no newly written row may carry the legacy marker: ${persisted.map { it.messageText }}",
            persisted.any { it.messageText.startsWith(CHAT_ERROR_PREFIX_FA) },
        )
    }

    // ================================================================
    // Legacy rows: still never replayed into a request.
    // ================================================================
    @Test
    fun aLegacyErrorRowIsStillRefusedAsMemory() {
        val rows = listOf(
            row(1, ChatMessageEntity.ROLE_USER, QUESTION),
            row(2, ChatMessageEntity.ROLE_ASSISTANT, CHAT_ERROR_PREFIX_FA + GOOGLE_REFUSED),
            row(3, ChatMessageEntity.ROLE_ASSISTANT, ANSWER),
        )

        val turns = chatTurnsOf(rows)

        assertEquals(listOf(QUESTION, ANSWER), turns.map { it.text })
        assertFalse(
            "our own words must never be sent as a model turn: ${turns.map { it.text }}",
            turns.any { it.text.contains(CHAT_ERROR_PREFIX_FA) },
        )
    }

    @Test
    fun aLegacyErrorRowIsRefusedWithoutLosingTheAnswerBesideIt() {
        val rows = listOf(
            row(1, ChatMessageEntity.ROLE_ASSISTANT, CHAT_ERROR_PREFIX_FA + SANCTION_BLOCKED),
            row(2, ChatMessageEntity.ROLE_ASSISTANT, ANSWER),
        )

        assertEquals(
            listOf(GeminiHistoryTurn(role = GEMINI_ROLE_MODEL, text = ANSWER)),
            chatTurnsOf(rows),
        )
    }

    @Test
    fun aFailedSendStillLeavesTheUsersOwnRowReplayable() {
        // The question is stored before the request and T-19 does not touch it: dropping the user
        // row too would shorten the conversation memory instead of only removing a fake model turn,
        // and deleting stored rows is not this fix's to make.
        val rows = listOf(row(1, ChatMessageEntity.ROLE_USER, QUESTION))

        assertEquals(
            listOf(GeminiHistoryTurn(role = GEMINI_ROLE_USER, text = QUESTION)),
            chatTurnsOf(rows),
        )
    }

    // ================================================================
    // The surface a failure does reach.
    // ================================================================
    @Test
    fun theFailureReachesTheUserInItsOwnWordsAsABanner() {
        // With nothing stored, the banner is the only place a failure appears, so the words the
        // client produced must survive to it, and no banner means nothing went wrong.
        assertEquals(
            GOOGLE_REFUSED,
            chatErrorToShow(currentError = GOOGLE_REFUSED, isSending = false),
        )
        assertNull(chatErrorToShow(currentError = null, isSending = false))
    }

    @Test
    fun theLegacyMarkerIsStillPersianScript() {
        // [chatTurnsOf] matches on this exact prefix, so one wrong codepoint in the constant would
        // silently let the old error rows back into every request as model turns.
        assertTrue(
            "the marker must stay Persian/Arabic script: $CHAT_ERROR_PREFIX_FA",
            CHAT_ERROR_PREFIX_FA.any { it in '\u0600'..'\u06FF' },
        )
        assertTrue("the marker must not have been emptied", CHAT_ERROR_PREFIX_FA.isNotBlank())
    }

    private fun row(id: Long, role: String, messageText: String): ChatMessageEntity = ChatMessageEntity(
        id = id,
        role = role,
        messageText = messageText,
        timestamp = 1_700_000_000_000L + id,
    )

    private companion object {
        private const val QUESTION = "how much is 1250 toman in rial"
        private const val ANSWER = "1250 toman is 12500 rial"
        private const val NO_KEY = "api key not configured"
        private const val GOOGLE_REFUSED = "google refused the request (quota)"
        private const val SANCTION_BLOCKED = "geographic block (code 403)"
    }
}
