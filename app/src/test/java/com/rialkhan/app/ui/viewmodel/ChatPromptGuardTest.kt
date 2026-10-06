package com.rialkhan.app.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-18 — the quota guard is one pure sentence, so the rule «what gets refused» is asserted here
 * rather than inferred from a screen.
 */
class ChatPromptGuardTest {

    @Test
    fun allowsAnythingUpToTheCeiling() {
        assertNull(chatPromptTooLongFa(""))
        assertNull(chatPromptTooLongFa("چند ریال؟"))
        assertNull(chatPromptTooLongFa("ا".repeat(MaxChatPromptChars)))
    }

    @Test
    fun refusesTheFirstCharacterPastTheCeiling() {
        assertNotNull(chatPromptTooLongFa("ا".repeat(MaxChatPromptChars + 1)))
    }

    @Test
    fun statesTheCeilingInPersianDigitsAndNamesWhoseQuotaItIs() {
        val refusal = chatPromptTooLongFa("ا".repeat(MaxChatPromptChars + 1))
        assertTrue(
            "the limit must be readable in the app's own digits: $refusal",
            refusal!!.contains("۶٬۰۰۰") || refusal.contains("۶۰۰۰"),
        )
        assertTrue("the user's own key is what is being spent: $refusal", refusal.contains("کلیدِ خودتان"))
        assertTrue(
            "no latin digit may appear in a Persian refusal: $refusal",
            refusal.none { it.isDigit() && it.code < 128 },
        )
    }

    @Test
    fun theCeilingIsOneNumberSharedByTheGuardAndItsMessage() {
        assertEquals(6_000, MaxChatPromptChars)
    }
}
