package com.rialkhan.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The token decision on its own, with no Android and no Play Services call.
 *
 * [decideTokenRequest] is the privacy promise made executable: this app may hold a token for its own
 * hidden app-data folder and for nothing else. The wider scopes are asserted as *not Ready* on
 * purpose, because a class that could hand back a `drive.file` or full-Drive token would no longer be
 * the narrow thing the settings screen claims to be.
 */
class TokenRequestDecisionTest {

    private val appData = DriveBackupProtocol.APP_DATA_SCOPE

    /** A resolution is consent still owed, and a pending consent is never a fetched token. */
    @Test
    fun aPendingResolutionIsConsentAndNotAReadyToken() {
        val decision = decideTokenRequest(
            requestedScope = appData,
            hasSession = true,
            hasResolution = true,
            accessToken = "ya29.a0AfB_byC",
        )

        assertEquals(TokenDecision.NeedsConsent, decision)
        assertFalse("consent owed is not a token in hand", decision is TokenDecision.Ready)
    }

    @Test
    fun aBlankOrMissingTokenIsNeverReadAsReady() {
        for (token in listOf(null, "", "   ", "\t")) {
            val decision = decideTokenRequest(
                requestedScope = appData,
                hasSession = true,
                hasResolution = false,
                accessToken = token,
            )
            assertFalse("a blank token ($token) cannot back anything up", decision is TokenDecision.Ready)
            assertTrue(decision is TokenDecision.Refused)
        }
    }

    /** The scope guard, which is the whole reason the backup lives inside the user's own app folder. */
    @Test
    fun aScopeWiderThanTheAppFolderIsRefused() {
        val wider = listOf(
            "https://www.googleapis.com/auth/drive.file",
            "https://www.googleapis.com/auth/drive",
            "https://www.googleapis.com/auth/drive.readonly",
            "https://www.googleapis.com/auth/spreadsheets",
            "",
        )
        for (scope in wider) {
            val decision = decideTokenRequest(
                requestedScope = scope,
                hasSession = true,
                hasResolution = false,
                accessToken = "ya29.a0AfB_byC",
            )

            assertFalse("$scope must never produce a token here", decision is TokenDecision.Ready)
            assertTrue("$scope must be refused", decision is TokenDecision.Refused)
            val reason = (decision as TokenDecision.Refused).reasonFa
            assertTrue("the refusal is shown in Persian, not as an exception string", reason.hasPersianLetters())
        }
    }

    /** A typo in the guard would silently widen what the app can read, so the accepted value is pinned. */
    @Test
    fun onlyTheAppDataScopeIsAccepted() {
        assertEquals("https://www.googleapis.com/auth/drive.appdata", appData)

        val decision = decideTokenRequest(
            requestedScope = appData,
            hasSession = true,
            hasResolution = false,
            accessToken = "ya29.a0AfB_byC",
        )
        assertEquals(TokenDecision.Ready("ya29.a0AfB_byC"), decision)
        assertEquals("the token travels unchanged", "ya29.a0AfB_byC", (decision as TokenDecision.Ready).token)
    }

    /** No session means no account a token could belong to; that is a state, not an error. */
    @Test
    fun nobodySignedInIsReportedAsNoSession() {
        val decision = decideTokenRequest(
            requestedScope = appData,
            hasSession = false,
            hasResolution = false,
            accessToken = "ya29.a0AfB_byC",
        )

        assertEquals(TokenDecision.NoSession, decision)
        assertFalse("a token for no account is not a token this app may spend",
            decision is TokenDecision.Ready)
    }

    /** The whole table at once: exactly one row hands out a token, and it is the narrow one. */
    @Test
    fun readyIsTheOnlyCaseThatHandsOutAToken() {
        val cases = listOf(
            decideTokenRequest(appData, true, false, "ya29.a0AfB_byC"),
            decideTokenRequest(appData, true, true, "ya29.a0AfB_byC"),
            decideTokenRequest(appData, true, false, null),
            decideTokenRequest(appData, false, false, "ya29.a0AfB_byC"),
            decideTokenRequest("https://www.googleapis.com/auth/drive", true, false, "ya29.a0AfB_byC"),
        )

        assertTrue("one usable token out of five asks",
            cases.count { it is TokenDecision.Ready } == 1)
        assertTrue(
            "a refusal that says nothing is a lie waiting to happen",
            cases.filterIsInstance<TokenDecision.Refused>().none { it.reasonFa.isBlank() },
        )
    }

    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }

    private companion object {
        /** The Arabic block, which is where Persian letters live. */
        const val PERSIAN_BEGIN = 0x0600
        const val PERSIAN_END = 0x06FF
    }
}
