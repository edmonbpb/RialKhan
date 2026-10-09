package com.rialkhan.app.ui.screens

import com.rialkhan.app.util.LiveVoicePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B-51 — the two things the assistant is allowed to paint: a bubble row, and one composer row.
 *
 * The owner's complaint came from his own phone: the two single-letter avatar marks floating above the
 * bubbles (the assistant's Latin two-letter label and the user's one-letter U+0634 label), and a voice
 * key that had a full-width band of its own instead of sitting beside the send button. Deleting a
 * `Text` from a Composable and moving one Composable into another are both invisible to a plain JVM
 * test, so each item is defended twice: by the decisions the rows genuinely make without Compose
 * (`messageBubbleEdge`, `voiceToggleContentDescription`, both read by the renderer), and by guards
 * that read the two rows' own bodies off disk. Those source-reading ones are WIRING guards, not
 * behaviour guards — they can only prove the letters never came back and the key never moved out.
 *
 * Every Persian phrase here is written as codepoint escapes so this file stays pure ASCII and each
 * assertion states codepoints, not a shape on screen.
 */
class AssistantScreenAvatarAndVoiceKeyTest {

    // ================================================================
    // B-51 item 1 — the letter avatars are gone, and nothing replaced them.
    // ================================================================
    @Test
    fun aMessageRowPaintsNoAvatarLetterForEitherSpeaker() {
        val row = bodyOf(ASSISTANT_SCREEN, "private fun ChatMessageItem(")

        assertFalse(
            "B-51: the assistant avatar letter is back in the message row — the owner asked for both " +
                "marks removed, with no substitute",
            row.contains(QUOTED_AI_LABEL),
        )
        assertFalse(
            "B-51: the user avatar letter (U+0634 alone in quotes) is back in the message row",
            row.contains(QUOTED_SHIN_LABEL),
        )
        assertFalse(
            "an avatar circle means a letter came back with it: the 32.dp box was the avatar badge " +
                "and nothing else in this row uses it",
            row.contains("size(32.dp)"),
        )
        assertFalse(
            "the owner asked for the marks gone, not re-skinned: no icon may take their place in " +
                "the message row",
            row.contains("Icons."),
        )
    }

    @Test
    fun anAssistantBubbleHoldsTheEndEdgeAndAUserBubbleTheStartEdge() {
        // The row had three children before B-51 and two after; which edge the bubble lands on is now
        // the whole difference between "you spoke" and "the assistant spoke", so a flip is a real
        // regression and not a cosmetic one.
        assertEquals(
            "the assistant answer belongs on the end edge of the row",
            BubbleEdge.End,
            messageBubbleEdge(isUser = false),
        )
        assertEquals(
            "the user question belongs on the start edge of the row",
            BubbleEdge.Start,
            messageBubbleEdge(isUser = true),
        )
    }

    @Test
    fun theMessageRowStillAsksThatOneRuleForItsArrangement() {
        val row = bodyOf(ASSISTANT_SCREEN, "private fun ChatMessageItem(")

        assertTrue(
            "B-51: the message row no longer consults messageBubbleEdge, so the edge it paints on is " +
                "back to an inline guess nothing defends",
            row.contains("messageBubbleEdge("),
        )
    }

    // ================================================================
    // B-51 item 2 — the voice key belongs to the composer row, beside send.
    //
    // The named break lives here: put the key back out of `ChatInputBar` and the first test below
    // goes red. Nothing in item 1 reads these bodies, so the two items cannot redden each other.
    // ================================================================
    @Test
    fun theVoiceKeyIsPaintedByTheComposerRowAndNotByTheScreenColumn() {
        val composer = bodyOf(ASSISTANT_SCREEN, "private fun ChatInputBar(")
        val screen = bodyOf(ASSISTANT_SCREEN, "fun AssistantScreen(")

        assertTrue(
            "B-51: the voice key left the composer row again — it must be painted inside ChatInputBar, " +
                "not as a strip the screen stacks above it",
            composer.contains("voiceToggleContentDescription("),
        )
        assertTrue(
            "B-51: the composer paints a voice key nobody can press",
            composer.contains("onClick = onVoiceToggle"),
        )
        assertFalse(
            "B-51: the full-width strip is back in the screen column, which is the thing the owner " +
                "complained about",
            screen.contains("LiveVoicePanel("),
        )
    }

    @Test
    fun thatRowPaintsTheVoiceKeyBesideTheSendKeyOnTheFloorSizedTarget() {
        val composer = bodyOf(ASSISTANT_SCREEN, "private fun ChatInputBar(")
        val voiceKey = composer.indexOf("onClick = onVoiceToggle")
        val sendKey = composer.indexOf("onClick = onSend")

        assertTrue(
            "both keys have to be in the composer body for their order to mean anything",
            voiceKey >= 0 && sendKey >= 0,
        )
        assertTrue(
            "B-51: the voice key is not beside send — it is painted after it in the same row",
            voiceKey < sendKey,
        )
        assertTrue(
            "B-51: the moved key shrank below the 48dp touch floor this repo already audits",
            composer.substring(voiceKey, sendKey).contains("Modifier.size(MinTouchTarget)"),
        )
    }

    @Test
    fun theVoiceKeyStillNamesItselfForEveryPhaseItCanBeSeenIn() {
        val idle = voiceToggleContentDescription(LiveVoicePhase.IDLE)
        val open = voiceToggleContentDescription(LiveVoicePhase.LISTENING)

        assertTrue(
            "a voice key with no label is an a11y regression, not a simplification",
            idle.isNotBlank() && open.isNotBlank(),
        )
        assertTrue(
            "the key has to say which way it toggles: $idle and $open are the same words",
            idle != open,
        )
        assertEquals(
            "the idle key must announce the start of a voice session, in the exact words the strip " +
                "used (U+0634 U+0631 U+0648 U+0639 ...) so nothing drifted when the control moved",
            "\u0634\u0631\u0648\u0639 \u0645\u06A9\u0627\u0644\u0645\u0647\u0654 \u0635\u0648\u062A\u06CC",
            idle,
        )
        assertEquals(
            "every open phase must announce stopping the session, in the words StopListeningButton " +
                "already uses, so the two controls cannot drift apart on the same action",
            "\u062A\u0648\u0642\u0641 \u0645\u06A9\u0627\u0644\u0645\u0647\u0654 \u0635\u0648\u062A\u06CC",
            voiceToggleContentDescription(LiveVoicePhase.THINKING),
        )
        assertEquals(
            "SPEAKING still holds the microphone, so the key still offers to end it",
            open,
            voiceToggleContentDescription(LiveVoicePhase.SPEAKING),
        )
    }

    // ================================================================
    // Helpers copied from ReceiptAnswerTruncationTest.kt — the repo's way of reading one production
    // function without letting a comment or a missing file answer the question.
    // ================================================================
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the " +
                "first match could be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        assertTrue("no $signature in $relativePath", start >= 0)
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

    private companion object {
        const val ASSISTANT_SCREEN = "ui/screens/AssistantScreen.kt"

        /** `"AI"` — the assistant avatar literal, in ASCII. */
        const val QUOTED_AI_LABEL = "\"AI\""

        /** `"x"` where x is U+0634 — the user avatar literal, stated as codepoints. */
        const val QUOTED_SHIN_LABEL = "\"\u0634\""
    }
}
