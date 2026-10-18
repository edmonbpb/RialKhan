package com.rialkhan.app.ui.screens

import com.rialkhan.app.data.local.entity.ChatMessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B1/B2/B3/B4 — searching the stored conversation, and reaching it with no Google account.
 *
 * The owner asked for every past chat to stay on his own device and account with no limit, and for one
 * place inside the assistant that reads them and searches them. Storage was already uncapped, so this
 * holds the two things that were not: the matching rule the search box runs on, and the fact that the
 * box and the message list sit ahead of the sign-in branch instead of behind it.
 *
 * Everything up to [aMutationOfAStoredRowIsNeverIntroducedBySearching] is a BEHAVIOUR test — it runs the
 * rule the screen runs. The last three tests read production source off disk and are WIRING guards: they
 * can only prove the search box sits ahead of the account branch, that nothing gated hides a
 * stored-chat control, and that no Persian label was retyped. Nothing here opens the database: the rule
 * runs over the rows the screen already holds, which is the whole stored conversation.
 *
 * Every Persian phrase is written as codepoint escapes so this file stays pure ASCII and each assertion
 * states codepoints, not a shape on screen.
 */
class ChatHistorySearchTest {

    private companion object {
        /** «مالیات» — the word the Room sanity suite already keeps inside a chat question. */
        const val MALIYAT_FA = "\u0645\u0627\u0644\u06cc\u0627\u062a"

        /** «هفتگی» — from the weekly-shopping note the history search suite writes. */
        const val HAFTEGI_FA = "\u0647\u0641\u062a\u06af\u06cc"

        /** «خرید هفتگی», those two words in the order they sit in that note. */
        const val KHARID_HAFTEGI_FA = "\u062e\u0631\u06cc\u062f \u0647\u0641\u062a\u06af\u06cc"

        /** «آیا این رسید مالیات بر ارزش افزوده دارد؟» — stored as the sanity suite writes it. */
        const val QUESTION_FA =
            "\u0622\u06cc\u0627 \u0627\u06cc\u0646 \u0631\u0633\u06cc\u062f \u0645\u0627\u0644\u06cc\u0627\u062a " +
                "\u0628\u0631 \u0627\u0631\u0632\u0634 \u0627\u0641\u0632\u0648\u062f\u0647 \u062f\u0627\u0631\u062f\u061f"

        const val FIGURE = "1485000"

        const val ASSISTANT_SCREEN = "AssistantScreen.kt"
    }

    /** The conversation the table hands the screen: oldest first, which is the order it is read in. */
    private val stored = listOf(
        message(id = 1L, role = ChatMessageEntity.ROLE_USER, text = QUESTION_FA),
        message(id = 2L, role = ChatMessageEntity.ROLE_ASSISTANT, text = "VAT on this receipt: $FIGURE"),
        message(id = 3L, role = ChatMessageEntity.ROLE_USER, text = "$KHARID_HAFTEGI_FA $FIGURE"),
        message(id = 4L, role = ChatMessageEntity.ROLE_ASSISTANT, text = "GEMINI says the total is fine"),
        message(id = 5L, role = ChatMessageEntity.ROLE_ASSISTANT, text = "50% of the receipt is VAT"),
    )

    // ================================================================
    // B4 — the matching rule the search box runs.
    // ================================================================
    @Test
    fun aBlankQueryIsNotASearchAndKeepsEveryStoredMessage() {
        for (blank in listOf("", " ", "   ", "\t", "\n")) {
            assertEquals(
                "an emptied box has to show the whole conversation again, not nothing",
                stored,
                visibleChatMessages(stored, blank),
            )
        }
    }

    @Test
    fun aPersianNeedleKeepsOnlyTheMessagesThatHoldIt() {
        assertEquals(listOf(1L), visibleChatMessages(stored, MALIYAT_FA).map { it.id })
        assertEquals(listOf(3L), visibleChatMessages(stored, HAFTEGI_FA).map { it.id })
    }

    @Test
    fun aNeedleTypedWithSpaceAroundItStillFindsItsMessage() {
        assertEquals(listOf(1L), visibleChatMessages(stored, "  $MALIYAT_FA  ").map { it.id })
        assertEquals(listOf(2L, 3L), visibleChatMessages(stored, " $FIGURE ").map { it.id })
    }

    /**
     * One difference worth naming out loud: the history box splits a query into words and demands all of
     * them, while this rule reads the query as one phrase, because the storage-side query it mirrors is
     * one LIKE over one column. Word order therefore matters here.
     */
    @Test
    fun aPhraseIsMatchedAsOnePhraseNotAsIndependentWords() {
        assertEquals(listOf(3L), visibleChatMessages(stored, KHARID_HAFTEGI_FA).map { it.id })
        assertEquals(
            "the words of a phrase were allowed to answer in either order",
            emptyList<Long>(),
            visibleChatMessages(stored, "$HAFTEGI_FA \u062e\u0631\u06cc\u062f").map { it.id },
        )
    }

    @Test
    fun aLatinNeedleIgnoresTheCaseTheModelAnsweredIn() {
        assertEquals(listOf(4L), visibleChatMessages(stored, "gemini").map { it.id })
        assertEquals(listOf(4L), visibleChatMessages(stored, "GEmInI").map { it.id })
        assertTrue("a pasted uppercase phrase found nothing", chatMessageMatchesQuery(row(2L), "VAT ON THIS RECEIPT"))
    }

    @Test
    fun aQueryNeverReordersNeverGroupsAndNeverInventsRows() {
        val hits = visibleChatMessages(stored, "VAT")

        assertEquals("rows that do not hold the phrase were painted", listOf(2L, 5L), hits.map { it.id })
        assertEquals("the stored order is the read order: nothing was sorted", listOf(2L, 5L), hits.map { it.id })
        assertSame("the row on screen has to be the row in the table", stored[1], hits[0])
    }

    /**
     * What the rule deliberately does NOT do: a search box reading `%` or `_` as wildcards would match
     * rows the user never typed. Finding what was typed is the answer, so this moves only if that changes.
     */
    @Test
    fun aWildcardTypedAsACharacterIsNotTreatedAsAWildcard() {
        assertEquals(listOf(5L), visibleChatMessages(stored, "%").map { it.id })
        assertEquals(
            "an underscore was read as one-any-character instead of itself",
            emptyList<Long>(),
            visibleChatMessages(stored, "_AT").map { it.id },
        )
    }

    @Test
    fun clearingTheQueryBringsBackTheWholeConversation() {
        assertEquals(1, visibleChatMessages(stored, MALIYAT_FA).size)
        assertEquals(stored, visibleChatMessages(stored, ""))
    }

    @Test
    fun aMutationOfAStoredRowIsNeverIntroducedBySearching() {
        val original = stored.map { it.messageText }
        visibleChatMessages(stored, FIGURE).forEach { chatMessageMatchesQuery(it, MALIYAT_FA) }

        assertEquals(
            "searching is a read: the row it prints has to be the row that was stored",
            original,
            stored.map { it.messageText },
        )
    }

    // ================================================================
    // B1/B3 — wiring guards, read off the source. They prove the shape, never a run.
    // ================================================================
    /**
     * B3 — the whole point. This app opens with no login at all, so a user with no Google account has to
     * be able to read and search what is stored. The composer is the only thing the account branch is
     * allowed to swap, and everything from that branch down is composer or sign-in card.
     */
    @Test
    fun theSearchBoxAndTheStoredListSitAheadOfTheSignInBranch() {
        val screen = bodyOf(ASSISTANT_SCREEN, "fun AssistantScreen(")
        val gate = screen.indexOf("if (driveAccount.isNullOrBlank()) {")
        assertTrue("the account branch is gone, so this guard proves nothing", gate >= 0)

        val searchBox = screen.indexOf("ChatSearchField(")
        val rows = screen.indexOf("items = visibleMessages,")
        assertTrue("no search box is mounted at all", searchBox >= 0)
        assertTrue("the list is not fed by the filtered rows", rows >= 0)
        assertTrue(
            "B3: the search box ($searchBox) or the filtered list ($rows) is mounted at or after the " +
                "account branch ($gate), which is how reading stored chats becomes a signed-in feature",
            searchBox in 0 until gate && rows in 0 until gate,
        )

        val gated = screen.substring(gate)
        assertTrue("the account branch no longer holds the sign-in card", gated.contains("AssistantSignInCard("))
        assertTrue("the account branch no longer holds the composer", gated.contains("ChatInputBar("))
        assertFalse(
            "B3: something the account branch can hide was moved inside it",
            gated.contains("ChatSearchField(") || gated.contains("visibleMessages") || gated.contains("items("),
        )
    }

    /** B2 — the clear control was already wired to the whole conversation; a search must not have narrowed it. */
    @Test
    fun theClearControlIsStillOfferedTheWholeListNotTheMatchList() {
        val screen = bodyOf(ASSISTANT_SCREEN, "fun AssistantScreen(")

        assertTrue(
            "the clear button now counts the filtered rows, so it vanishes on a search that matches " +
                "nothing and the user cannot empty the conversation",
            screen.contains("messageCount = chatHistory.size"),
        )
        assertFalse(
            "clearing was pointed at the filtered list",
            screen.contains("messageCount = visibleMessages.size"),
        )
    }



    /**
     * House rule, pinned: not one Persian character was retyped for this box. Each label is compared with
     * the very characters the file that owns them holds, so a dropped or swapped codepoint fails here
     * instead of arriving as a broken word on the owner's phone.
     */
    @Test
    fun theSearchBoxLabelsAreTheVeryCharactersTheHistoryScreenOwns() {
        val screen = sourceOf("ui/screens/AssistantScreen.kt").readText()
        val history = sourceOf("ui/screens/HistoryScreen.kt").readText()

        val searchKeys = firstLiteralOnLinesHolding(history, "contentDescription = ")
        val searchWord = searchKeys.single { it.split(' ').size == 1 }
        val clearWord = searchKeys.first { it.endsWith(" $searchWord") }
        val historyPlaceholder = firstLiteralOnLinesHolding(history, "text = ")
            .first { it.startsWith("$searchWord ") }

        assertEquals(searchWord, constValue(screen, "ChatSearchLabelFa"))
        assertEquals(clearWord, constValue(screen, "ChatSearchClearLabelFa"))

        // Both boxes must open with the same two words, and both are taken from the files that own them:
        // the history screen's placeholder first, the chat box's own label second. Compared as the first
        // two words rather than as a whole sentence, because the sentence after them is different on
        // purpose — one searches figures and notes, the other searches messages.
        val opening = twoWordOpening(constValue(screen, "ChatSearchPlaceholderFa"))
        assertEquals(
            "the box does not open with the history box's own two words",
            twoWordOpening(historyPlaceholder),
            opening,
        )
        assertTrue(
            "the history placeholder it was cut from no longer opens that way",
            historyPlaceholder.startsWith(opening),
        )
        assertEquals(
            "the match line has to count in the very word the header above it counts in",
            constValue(screen, "ChatSearchCountWordFa"),
            screen.lineSequence().first { "persianDigits(messageCount.toString())" in it }
                .substringAfter("} ").substringBefore('"'),
        )
    }

    /**
     * C1 — the whole message must be readable, and this is a SOURCE-SHAPE GUARD, not a run: this suite
     * is a plain JVM one and the screen cannot be composed here, so nothing below taps a bubble or sees
     * a window. What it holds is the shape that the tap depends on — the row is a control, the window
     * it opens prints the stored message in full, and the window has a way out. The behaviour witness for
     * this is a handset: tap a stored message, read it to its end, close it.
     *
     * A deliberate break that reddens this case: in `AssistantScreen`, inside `ChatMessageReader`, change
     * the full-text `Text` to the truncated shape the bubble uses — add `maxLines = 3` to it, or give
     * the scrolling column the bubble's `widthIn(max = 300.dp)`. Either one trips the "no cap" assertion
     * below. Removing `onClick = onOpen` from the bubble, or `onClose` from the reader's close control,
     * reddens the first and last assertions respectively.
     */
    @Test
    fun aStoredMessageOpensAWindowThatShowsTheWholeOfIt() {
        val screen = sourceOf("ui/screens/AssistantScreen.kt").readText()
        val item = bodyOf(ASSISTANT_SCREEN, "private fun ChatMessageItem(")
        val reader = bodyOf(ASSISTANT_SCREEN, "private fun ChatMessageReader(")

        // The row is a control, and the tap it hands up carries the very row that was tapped.
        assertTrue(
            "the stored bubble is painted but not tappable, so there is no way into the window",
            item.contains("onClick = onOpen"),
        )
        assertTrue(
            "the tap does not name which stored message to open",
            screen.contains("onOpen = { readableMessage = message }"),
        )

        // The window shows the whole stored text, not the bubble's slice of it.
        assertTrue(
            "the window prints something other than the stored message's own text",
            reader.contains("assistantDisplayText(message.messageText)"),
        )
        assertFalse(
            "the window caps the text it shows, which is the very defect it exists to remove",
            reader.contains("maxLines") || reader.contains("heightIn(max") || reader.contains("take("),
        )
        assertTrue(
            "the window cannot scroll, so a message longer than the screen still has an unread tail",
            reader.contains("verticalScroll"),
        )

        // There is a way out, and both routes out are the same call.
        assertTrue(
            "the window has no close control at all",
            reader.contains("onClick = onClose"),
        )
        assertTrue(
            "a tap outside or a back gesture dismisses nothing",
            reader.contains("Dialog(onDismissRequest = onClose)"),
        )

        // The bubble itself is left exactly as it was: capped and short, which is why the window exists.
        assertTrue(
            "the bubble stopped being the narrow column it was, so this guard reads the wrong thing",
            item.contains("widthIn(max = 300.dp)"),
        )
    }

    // ================================================================
    // Helpers — the repo's way of reading one production function without letting a comment or a
    // missing file answer the question (same shape AssistantScreenAvatarAndVoiceKeyTest uses).
    // ================================================================
    private fun message(id: Long, role: String, text: String) = ChatMessageEntity(
        id = id,
        role = role,
        messageText = text,
        timestamp = id,
    )

    private fun row(id: Long): ChatMessageEntity = stored.first { it.id == id }

    /** The body of one function, comments stripped, sliced on a signature that has to be unique. */
    private fun bodyOf(fileName: String, signature: String): String {
        val code = sourceOf("ui/screens/$fileName").readText()
        assertEquals(
            "the signature this test slices on must name exactly one function",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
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
     * The first quoted literal on every line that holds [marker], with escapes already turned back into
     * characters — the way to read a label off a screen without typing that label.
     */
    private fun firstLiteralOnLinesHolding(code: String, marker: String): List<String> =
        code.split('\n').mapNotNull { line ->
            val at = line.indexOf(marker)
            if (at < 0) return@mapNotNull null
            val rest = line.substring(at + marker.length)
            val open = rest.indexOf('"')
            if (open < 0) return@mapNotNull null
            rest.substring(open + 1).substringBefore('"')
        }.filter { it.isNotBlank() }

    /** The string value of a `private const val NAME = "..."` line. */
    private fun constValue(code: String, name: String): String {
        val line = code.split('\n').firstOrNull { it.trim().startsWith("private const val $name") }
            ?: throw AssertionError("no private const val $name in the source")
        return line.substringAfterLast('=').trim().removeSurrounding("\"")
    }

    /** The first two words of a phrase, with the trailing space kept so `startsWith` compares like-for-like. */
    private fun twoWordOpening(phrase: String): String =
        phrase.split(' ').take(2).joinToString(" ") + " "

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
