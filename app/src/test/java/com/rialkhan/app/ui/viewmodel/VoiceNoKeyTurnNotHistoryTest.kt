package com.rialkhan.app.ui.viewmodel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-58 (one) — a spoken question with no key defined must never reach the chat table.
 *
 * Measured in B-40 and re-read off this tree for B-58: [runChatTurn] stored the `ROLE_USER` row first
 * and asked the model afterwards, so a room murmur caught on a device holding no key became permanent
 * history, rendered by the assistant tab as a question asked by voice. The register's clause (one) is
 * only "no key, no row". Nothing here asks whether what the engine heard *is* a real question — that
 * is clause (two) of the same row, it needs a figure measured on the owner's handset, and guessing one
 * is forbidden, so no confidence value, word count, or length floor appears in any arm of the rule.
 *
 * [MainViewModel] cannot be constructed on a JVM (it is an `AndroidViewModel` over Room and no
 * Robolectric jar resolves on this host — `GeminiProbeNoKeyGuardTest` records the same measurement),
 * so the ordering and the surfaces are pinned structurally, the way that class pins the probe guard,
 * while the decision itself runs as the pure function [chatTurnMayBeWritten].
 *
 * The rule this class must not break in either direction is T-19's, held by
 * [ChatErrorBannerNotHistoryTest]: a failure is a banner and never a chat row. So the refusal below is
 * required to stay on the banner ([aRefusedSpokenTurnIsStillSaidByTheBannerNotByTheTable]) and required
 * NOT to swallow the rows that are genuinely history ([aTypedQuestionWithNoKeyStoredIsStillWritten],
 * [anImageTurnWithNoTextIsStillWritten]) — dropping those would answer one over-reach with another.
 */
class VoiceNoKeyTurnNotHistoryTest {

    /** A plausible full-length key; the rule under test only ever asks "is it blank". */
    private val aKey = "AIza" + "a".repeat(35)

    // ================================================================
    // The gate, as a decision — each arm has one break of its own.
    // ================================================================

    /**
     * B-58 (one) itself. Break: delete the `isVoice && apiKey.isBlank()` arm.
     */
    @Test
    fun aSpokenQuestionWithNoKeyStoredIsNotWrittenToHistory() {
        assertFalse(
            "a murmur with no key to answer it became a permanent row again — this is B-58 (one)",
            chatTurnMayBeWritten(apiKey = "", prompt = "yes yes yes yes", isVoice = true, hasImage = false),
        )
    }

    /**
     * The refusal must not turn into "never store a spoken question", which is the shape this fix could
     * most easily take. Break: make the last arm `else -> !isVoice`, so the gate refuses audio as a
     * kind rather than refusing it for want of a key.
     */
    @Test
    fun aSpokenQuestionWithAKeyStoredIsStillWritten() {
        assertTrue(
            "a real spoken question with a real key must still be stored, or the voice loop has no " +
                "conversation to remember",
            chatTurnMayBeWritten(apiKey = aKey, prompt = "how much is 1250 toman in rial", isVoice = true, hasImage = false),
        )
    }

    /**
     * The other half of the same boundary: the key question is asked of audio, not of the person. A
     * typed question is an action with hands, and T-19 keeps the user's own row replayable
     * ([chatTurnsOf]), so widening the gate past `isVoice` would drop history the register never named.
     * Break: drop `isVoice &&` from the key arm.
     */
    @Test
    fun aTypedQuestionWithNoKeyStoredIsStillWritten() {
        assertTrue(
            "the gate reached past the voice door and stopped storing questions the user typed",
            chatTurnMayBeWritten(apiKey = "", prompt = "how much is 1250 toman in rial", isVoice = false, hasImage = false),
        )
    }

    /**
     * Nothing to ask is no turn. Break: delete the `prompt.isBlank() && !hasImage` arm.
     */
    @Test
    fun aTurnWithNoTextAndNoImageIsNotWritten() {
        assertFalse(
            "an empty turn was written down, which the table can only render as a blank bubble",
            chatTurnMayBeWritten(apiKey = aKey, prompt = "   ", isVoice = false, hasImage = false),
        )
    }

    /**
     * A receipt shot carries no text and is still a question: the picture is what is asked about, and
     * [runChatTurn] stores it as its own subject line. Break: shorten the arm to `prompt.isBlank()`.
     */
    @Test
    fun anImageTurnWithNoTextIsStillWritten() {
        assertTrue(
            "the blank-text arm swallowed the image-only turn, so a receipt analysis left no trace",
            chatTurnMayBeWritten(apiKey = aKey, prompt = "", isVoice = false, hasImage = true),
        )
    }

    /**
     * Offline Gemma answers without a key, so a spoken turn is allowed to reach the table once the
     * local mode is ready. Break: drop the `offlineReady` arm and the offline voice path loses memory.
     */
    @Test
    fun anOfflineReadyVoiceTurnIsAllowedWithNoApiKey() {
        assertTrue(
            "an offline-ready spoken question with no key was refused, so offline voice leaves no history",
            chatTurnMayBeWritten(
                apiKey = "",
                prompt = "how much is 1250 toman in rial",
                isVoice = true,
                hasImage = false,
                offlineReady = true,
            ),
        )
        assertFalse(
            "an offline-unready spoken question with no key was written, which is B-58 (one) again",
            chatTurnMayBeWritten(
                apiKey = "",
                prompt = "how much is 1250 toman in rial",
                isVoice = true,
                hasImage = false,
                offlineReady = false,
            ),
        )
    }

    // ================================================================
    // The ordering — the point of the clause, and the thing a pure function cannot prove alone.
    // ================================================================

    /**
     * Refusing before the write, not after. Roll-back is the worse answer: a stop between the insert
     * and the delete leaves the row behind, which is the defect this row names. Break: move the
     * `if (chatTurnMayBeWritten(` wrapper below the `chatRepository.insertMessage(` it guards.
     */
    @Test
    fun theTableIsAskedForPermissionBeforeTheQuestionIsStored() {
        val body = bodyOf("private suspend fun runChatTurn(")

        val gate = body.indexOf("chatTurnMayBeWritten(")
        val insert = body.indexOf("chatRepository.insertMessage(")
        assertTrue("the turn is no longer asked about at all before the table is written", gate >= 0)
        assertTrue("no insert of the question is readable in the body, so this test would judge nothing", insert >= 0)
        assertTrue("the question is stored before the gate decides, so a refused turn is already history",
            gate < insert)
        assertTrue("the gate is not the condition of the insert, so its answer is asked and then ignored",
            body.contains("if (chatTurnMayBeWritten("))
        assertEquals("the body must ask the gate once, not decide twice in two places",
            1, countOf(body, "chatTurnMayBeWritten("))
    }

    /**
     * The key half of the gate may not be a silent refusal: the person who touched the microphone has
     * to be told. The sentence is the client's own — a blank key makes `generateResponse` answer before
     * building a request — so the wording exists once and is not copied into this file or the ViewModel.
     * Break: delete the `_chatError.value = result.errorMessage` write.
     */
    @Test
    fun aRefusedSpokenTurnIsStillSaidByTheBannerNotByTheTable() {
        val body = bodyOf("private suspend fun runChatTurn(")

        assertTrue("a turn refused for want of a key now says nothing anywhere, so the press looks broken",
            body.contains("_chatError.value = result.errorMessage"))
        assertTrue("the refusal no longer travels as a failure the banner can render",
            body.contains("if (result is GeminiResult.Error)"))
    }

    /**
     * The refusal must not become a sentence in the history — that is the rule
     * [ChatErrorBannerNotHistoryTest] exists for. The table may receive exactly two rows from one turn:
     * the gated question and whatever [chatRowsToPersistFor] hands over for a real answer, and the only
     * assistant row built anywhere in this file is the one that rule builds.
     * Break: add an unguarded `chatRepository.insertMessage(` of a refusal sentence after the banner write.
     */
    @Test
    fun onlyTheGatedQuestionAndAGenuineAnswerEverReachTheTable() {
        val body = bodyOf("private suspend fun runChatTurn(")

        assertEquals("one turn may write two rows at most, and the refusal is not a third",
            2, countOf(body, "chatRepository.insertMessage("))
        assertEquals("the only user row a turn writes is the gated one",
            1, countOf(body, "ChatMessageEntity.ROLE_USER"))
        assertEquals("no reply row is built at the call site, only through T-19's rule",
            0, countOf(body, "ChatMessageEntity.ROLE_ASSISTANT"))
        assertEquals("rows the table receives for the reply come from T-19's rule and nowhere else",
            1, countOf(body, "chatRowsToPersistFor("))
        assertEquals("a refusal given wording of its own would be a second copy of the client's " +
            "sentence, and a stored one at that",
            1, countOf(codeOf("ui/viewmodel/MainViewModel.kt"), "role = ChatMessageEntity.ROLE_ASSISTANT"))
    }

    /**
     * Brief item 4, pinned rather than asserted in prose: [runChatTurn] never consults the stored
     * session, so a chat turn is never conditioned on who is signed in and no account state can narrow
     * it. Break: add an `accessState.value` read to the body.
     */
    @Test
    fun noSessionIsConsultedByTheTurnSoATurnIsNeverConditionedOnTheAccount() {
        val body = bodyOf("private suspend fun runChatTurn(")

        assertEquals("the chat turn grew a session test it never had, so its behaviour changed here",
            0, countOf(body, "accessState"))
    }

    /**
     * The voice door refuses an empty transcript as its own door, the way `sendChatMessage` refuses an
     * empty field — otherwise a refused turn could still be asked of the model and have its answer
     * stored with no question beside it. Break: delete the `if (heard.isBlank()) return null` line.
     */
    @Test
    fun aHeardTurnWithNothingInItIsRefusedAtItsOwnDoor() {
        val body = bodyOf("private suspend fun askAssistantVoice(")

        val blank = body.indexOf("if (heard.isBlank()) return null")
        val turn = body.indexOf("runChatTurn(")
        assertTrue("nothing heard is no longer refused before the turn runs", blank >= 0)
        assertTrue("the turn is not readable in the body, so this test would judge nothing", turn >= 0)
        assertTrue("the empty transcript reaches the turn, which would ask the model with nothing to ask",
            blank < turn)
    }

    // ================================================================
    // Helpers, copied from GeminiProbeNoKeyGuardTest rather than invented.
    // ================================================================

    private fun countOf(haystack: String, needle: String): Int = haystack.split(needle).size - 1

    /**
     * A source file with its comment lines dropped, so a promise cannot be satisfied by the prose that
     * describes the promise.
     */
    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

    /**
     * The body of one function of the production ViewModel, comment lines dropped and braces matched.
     */
    private fun bodyOf(signature: String): String {
        val code = sourceOf("ui/viewmodel/MainViewModel.kt").readText()
        assertEquals("the signature this test slices on must name exactly one function, or the " +
            "first match could be judged instead of the intended one",
            1, code.split(signature).size - 1)
        val start = code.indexOf(signature)
        assertTrue("no $signature in the file this test reads", start >= 0)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /**
     * One production source file, tried from the module directory Gradle runs a test task in and from
     * the repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
