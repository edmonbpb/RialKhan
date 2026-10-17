package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Drive account card, tested off-device.
 *
 * The card used to list whatever Google accounts the *device* held and let a tap remember one of
 * those names, while the sync route asked the platform for a token for it — a name the app could
 * hold without ever having signed in to, and which most handsets would not hand a token for. That
 * is how a settings screen once read «درایو فعال» for a person with no session at all.
 *
 * Both lines below are derived from the one fact that replaced the picker: the address the live
 * session holds, or none. They are pure and Android-free on purpose, so the two things that must
 * never happen — an invented address, and a not-signed-in card that still offers to upload — are
 * pinned without a device, a ViewModel or Robolectric.
 */
class DriveAccountCardTest {

    // ================================================================
    // No session: the card says so, and never names an address.
    // ================================================================
    @Test
    fun aMissingAccountIsTheSameSentenceAsABlankOne() {
        val forNull = driveAccountLabelFa(null)
        val forEmpty = driveAccountLabelFa("")
        val forSpaces = driveAccountLabelFa("   ")

        assertEquals("null, empty and whitespace must not produce three different cards", forNull, forEmpty)
        assertEquals(forNull, forSpaces)
    }

    @Test
    fun theNotSignedInLineNamesNoAddress() {
        // The whole point of dropping the typed-email path: the card may not put an address on screen
        // that no identity provider vouched for.
        val line = driveAccountLabelFa(null)

        assertFalse("no session must not print an address: $line", line.contains('@'))
        assertTrue(
            "the line must name the control in this same card that does buy a session: $line",
            line.contains(SIGN_IN_CONTROL_LABEL),
        )
    }

    @Test
    fun aNotSignedInCardNeverOffersTheDriveRows() {
        for (absent in listOf(null, "", "   ")) {
            assertFalse(
                "a card with no session must not enable a sync: [$absent]",
                driveBackupEnabled(absent),
            )
        }
    }

    // ================================================================
    // A session: that address, and nothing about it rewritten.
    // ================================================================
    @Test
    fun theSignedInLineCarriesTheAddressVerbatim() {
        val email = "sara.rahimi77@gmail.com"

        assertTrue(
            "the live address must appear untouched: ${driveAccountLabelFa(email)}",
            driveAccountLabelFa(email).contains(email),
        )
    }

    @Test
    fun anAddressIsNotFoldedIntoTheNotSignedInLine() {
        assertNotEquals(
            "a session must read differently from no session",
            driveAccountLabelFa(null),
            driveAccountLabelFa("ali@gmail.com"),
        )
    }

    @Test
    fun anyRealAddressEnablesTheDriveRows() {
        for (email in listOf("a@b.co", "s.khan@rialkhan.com", " user@gmail.com ")) {
            assertTrue("a held address must enable the rows: [$email]", driveBackupEnabled(email))
        }
    }

    // ================================================================
    // The two halves agree, and the copy stays Persian.
    // ================================================================
    @Test
    fun theLabelAndTheEnableDecisionCannotDisagree() {
        // One fact drives a sentence and two buttons; if they could drift, the card would explain an
        // unavailable action or enable a disabled one.
        for (account in listOf(null, "", "  ", "user@gmail.com", "x.y@z.com")) {
            assertEquals(
                "[$account]: the banner and the buttons must answer the same question",
                driveBackupEnabled(account),
                driveAccountLabelFa(account) != driveAccountLabelFa(null),
            )
        }
    }

    @Test
    fun bothLinesArePersianAndCarryNoEnglishWords() {
        val lines = listOf(driveAccountLabelFa(null), driveAccountLabelFa("user@gmail.com"))

        for (line in lines) {
            assertTrue("expected Persian prose, got $line", line.any { it in '\u0600'..'\u06FF' })
        }

        // Only the not-signed-in line is pure prose: the other one quotes an address the person owns,
        // which is Latin by nature. Nothing here may add an English *word*, or a digit the app made up.
        val absent = driveAccountLabelFa(null)
        assertTrue(
            "the no-session line leaked Latin letters: $absent",
            absent.none { it in 'a'..'z' || it in 'A'..'Z' },
        )
        assertTrue("the no-session line leaked Latin digits: $absent", absent.none { it in '0'..'9' })
    }

    @Test
    fun theNotSignedInLinePromisesNothing() {
        // The failure and skip wording is the honest wording: a card that cannot back anything up must
        // not read like one that has.
        val absent = driveAccountLabelFa(null)

        assertTrue("the card must say the cloud backup is not open: $absent", absent.contains("نمی‌شود"))
    }

    private companion object {
        /**
         * The label the no-session banner quotes as the way in — the button `SettingsScreen.kt` renders
         * inside this same card, since the full-screen sign-in screen was deleted on 2026-10-17
         * (`docs/reports/raw/no-login-gate-contract-2026-10-17.md`). Rebuilt from codepoints, measured
         * off that file's own `DriveNoSessionFa` literal, so this guard cannot pass on a mangled shape
         * of the words and the card cannot name a control it no longer shows.
         */
        val SIGN_IN_CONTROL_LABEL = faText(
            0x0648, 0x0631, 0x0648, 0x062F, 0x0020, 0x0628, 0x0627, 0x0020,
            0x062D, 0x0633, 0x0627, 0x0628, 0x0020, 0x06AF, 0x0648, 0x06AF, 0x0644,
        )
    }
}

/**
 * Persian rebuilt from codepoints, so a guard cannot pass on a mangled shape of a sentence. Top-level
 * because the constant above lives in the companion object.
 */
private fun faText(vararg codepoints: Int): String = String(codepoints.map { it.toChar() }.toCharArray())
