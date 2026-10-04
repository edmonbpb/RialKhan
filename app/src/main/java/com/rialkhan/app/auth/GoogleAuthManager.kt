package com.rialkhan.app.auth

import android.accounts.AccountManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A Google account found on the device, ready to be offered for cloud backup. */
data class GoogleAccount(
    val name: String,
    val type: String,
)

sealed class DriveAuthState {
    object Idle : DriveAuthState()
    data class SignedIn(val accountName: String) : DriveAuthState()
    object NoAccounts : DriveAuthState()
    data class TokenUnavailable(val reasonFa: String) : DriveAuthState()
    data class Failed(val reasonFa: String) : DriveAuthState()
}

/**
 * PRD.md §4.6 — Google account selection for the encrypted backup feature.
 *
 * The app deliberately avoids a bundled `play-services-auth` dependency: it asks the platform
 * AccountManager for a Drive App Folder token for the account the user picks. Where the OS
 * refuses to hand out a token (Android accounts without Play Services, or work profiles), the
 * state says so in plain Persian instead of pretending the sign-in succeeded.
 */
class GoogleAuthManager(context: Context) {

    private val accountManager = AccountManager.get(context.applicationContext)

    fun availableAccounts(): List<GoogleAccount> =
        accountManager.getAccountsByType(ACCOUNT_TYPE)
            .map { GoogleAccount(name = it.name, type = it.type) }

    /** The bearer token for the Drive App Folder scope, or null when the platform declines. */
    suspend fun accessToken(accountName: String): String? = requestAccessToken(accountName)

    /**
     * Blocks on the platform account callback, so it must stay on [Dispatchers.IO].
     * `getResult(timeout)` is API 26 and this app supports API 24; the coroutine timeout is what
     * releases the UI while the platform call finishes.
     */
    private suspend fun requestAccessToken(accountName: String): String? = withContext(Dispatchers.IO) {
        val account = accountManager.getAccountsByType(ACCOUNT_TYPE)
            .firstOrNull { it.name == accountName }
            ?: return@withContext null
        try {
            withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
                val bundle = accountManager.getAuthToken(account, AUTH_TOKEN_TYPE, null, false, null, null)
                    .result
                bundle.getString(AccountManager.KEY_AUTHTOKEN)
            }
        } catch (error: Exception) {
            null
        }
    }

    /** The honest outcome, including the reason the platform declined. */
    suspend fun signIn(accountName: String): DriveAuthState {
        if (availableAccounts().none { it.name == accountName }) return DriveAuthState.NoAccounts
        val token = try {
            requestAccessToken(accountName)
        } catch (error: SecurityException) {
            null
        } catch (error: Exception) {
            return DriveAuthState.Failed("خطا در تماس با مدیر حساب گوگل: ${error.localizedMessage}")
        }
        return if (token.isNullOrBlank()) {
            DriveAuthState.TokenUnavailable(
                "اندروید اجازهٔ دریافت توکن دسترسی برای این حساب را نداد. این رفتار در " +
                    "Android accounts بدون Google Play Services طبیعی است؛ برای پشتیبان‌گیری " +
                    "از خروجی محلی استفاده کنید."
            )
        } else {
            DriveAuthState.SignedIn(accountName)
        }
    }

    fun signOut() {
        // Nothing to persist: the token is held only for the lifetime of a sync call.
    }

    private companion object {
        const val ACCOUNT_TYPE = "com.google"
        const val AUTH_TOKEN_TYPE = "https://www.googleapis.com/auth/drive.appdata"
        const val TOKEN_TIMEOUT_MS = 25_000L
    }
}
