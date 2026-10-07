package com.rialkhan.app.auth

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The `drive.appdata` bearer token, asked for at the moment it is spent.
 *
 * [DriveTokenSource] for the Firebase route: the address comes from the live Firebase session and the
 * token comes from Play Services' Authorization API, so the engine and the settings screen agree on
 * *who* a backup belongs to and no `AccountManager` permission is involved at all.
 *
 * **Nothing here caches a token.** An OAuth token for `drive.appdata` lives about an hour, and a
 * cached one is precisely how a backup that worked yesterday starts answering 401 today with nothing
 * in the app able to explain it. Re-asking costs the round trip the upload was making anyway, and the
 * provider itself returns the still-valid token when there is one.
 *
 * Refusing honestly is the whole point: no session, no consent, or no token all end as `null` from
 * [accessToken], which [CloudBackupEngine] turns into [SyncOutcome.Skipped] with the reason. A green
 * box is never built from an answer this class did not get.
 */
class GoogleDriveTokenSource(context: Context) : DriveTokenSource {

    private val appContext = context.applicationContext

    /**
     * What one token request actually produced, before anyone tries to use it.
     *
     * [NeedsConsent] exists because the provider's "ask the person first" answer is a real state of
     * the world and not a null: the [PendingIntent] it carries is the consent page, and the caller
     * starts it with `startIntentSenderForResult` and asks again afterwards.
     */
    sealed class TokenRequest {

        /** A usable bearer token for the app-data scope, valid for about an hour. */
        data class Ready(val token: String) : TokenRequest()

        /** Google needs the person to grant the scope; nothing was fetched yet. */
        data class NeedsConsent(val consent: PendingIntent) : TokenRequest()

        /** The request ran and was refused, with the reason to show as-is. */
        data class Refused(val reasonFa: String) : TokenRequest()

        /** No Firebase session, so there is no account a token could belong to. */
        data object NoSession : TokenRequest()
    }

    /**
     * The signed-in address, or null when nobody is signed in.
     *
     * Read off the live session rather than remembered, so a logout on either side cannot leave this
     * class naming an account it no longer has.
     */
    override val currentAccountName: String?
        get() = runCatching { FirebaseAuth.getInstance().currentUser?.email }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }

    /**
     * The token for [scope], or null.
     *
     * [CloudBackupEngine] calls this on the way to a socket, so every non-[TokenRequest.Ready] answer
     * has to be null: consent pending, a refusal and a missing session are all "no token right now",
     * which the engine reports as a skip instead of an upload.
     */
    override suspend fun accessToken(scope: String): String? =
        (request(scope) as? TokenRequest.Ready)?.token

    /**
     * Asks the provider and reports which of the four states it answered.
     *
     * [activity] is optional: the Authorization API accepts an application context, and consent is
     * delivered as a [PendingIntent] rather than needing a visible host, so a sync running with no
     * Activity on screen still gets an honest [TokenRequest.NeedsConsent] instead of a crash.
     */
    suspend fun request(scope: String, activity: Activity? = null): TokenRequest {
        // Refused before a request is built: this class may never ask for anything but the app folder.
        if (scope != DriveBackupProtocol.APP_DATA_SCOPE) return TokenRequest.Refused(SCOPE_REFUSED_FA)
        val hasSession = !currentAccountName.isNullOrBlank()
        // The wait is bounded: a provider that never answers must not leave a backup spinning.
        val answer = runCatching { withTimeoutOrNull(AUTHORIZE_WAIT_MS) { authorize(activity ?: appContext, currentAccountName) } }
        val authorization: AuthorizationResult? = answer.getOrNull()
        if (authorization == null) {
            val error = answer.exceptionOrNull()
            // A cancelled caller must stay cancelled; only the provider's own faults are reported.
            if (error is CancellationException) throw error
            return if (error == null) {
                TokenRequest.Refused(AUTHORIZE_TIMED_OUT_FA)
            } else {
                TokenRequest.Refused(authorizeFailedFa(error.localizedMessage ?: error.message))
            }
        }
        return when (
            val decision = decideTokenRequest(
                requestedScope = scope,
                hasSession = hasSession,
                hasResolution = authorization.hasResolution(),
                accessToken = authorization.accessToken,
            )
        ) {
            is TokenDecision.Ready -> TokenRequest.Ready(decision.token)
            is TokenDecision.Refused -> TokenRequest.Refused(decision.reasonFa)
            TokenDecision.NoSession -> TokenRequest.NoSession
            TokenDecision.NeedsConsent -> {
                // A resolution with no page to show is a refusal the user cannot act on, so it says so.
                val consent = runCatching { authorization.pendingIntent }.getOrNull()
                consent?.let { TokenRequest.NeedsConsent(it) } ?: TokenRequest.Refused(NO_CONSENT_FA)
            }
        }
    }

    private suspend fun authorize(context: Context, accountEmail: String?): AuthorizationResult {
        val builder = AuthorizationRequest.builder()
            // The scope is named here and nowhere else, so this class cannot be pointed at a
            // wider part of Drive by a caller.
            .setRequestedScopes(listOf(Scope(DriveBackupProtocol.APP_DATA_SCOPE)))
        // T-38 — naming the account is what a device with more than one Google account needs: without
        // it the provider answers for whichever account it last cached, and a token minted for that
        // one is refused by Drive with 403 while the app believes it holds `drive.appdata`.
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(android.accounts.Account(accountEmail, "com.google"))
        }
        return Identity.getAuthorizationClient(context).authorize(builder.build()).awaitResult()
    }

    internal companion object {
        /** How long the provider is given to answer before the sync is told there is no token. */
        const val AUTHORIZE_WAIT_MS = 25_000L
    }
}

/** The four states of a token request with no Android in them, so the rules are testable off-device. */
internal sealed class TokenDecision {
    data class Ready(val token: String) : TokenDecision()
    data object NeedsConsent : TokenDecision()
    data object NoSession : TokenDecision()
    data class Refused(val reasonFa: String) : TokenDecision()
}

/**
 * The privacy promise, as one pure decision.
 *
 * The scope guard comes first and is not negotiable: this class exists for `drive.appdata` and
 * nothing else, so a caller that asks for `drive.file` or the whole of Drive is refused before a
 * request is ever built. The app never reads a file the user did not put in its own hidden folder,
 * and this function is what keeps that claim true even if a call site gets careless.
 *
 * After that the order is the honest one: no session means there is no account to token; a
 * resolution means consent is still owed; and a result that carries a blank token is a refusal, not
 * a success with an empty string in it.
 */
internal fun decideTokenRequest(
    requestedScope: String,
    hasSession: Boolean,
    hasResolution: Boolean,
    accessToken: String?,
): TokenDecision = when {
    requestedScope != DriveBackupProtocol.APP_DATA_SCOPE -> TokenDecision.Refused(SCOPE_REFUSED_FA)
    !hasSession -> TokenDecision.NoSession
    hasResolution -> TokenDecision.NeedsConsent
    accessToken.isNullOrBlank() -> TokenDecision.Refused(NO_ISSUED_TOKEN_FA)
    else -> TokenDecision.Ready(accessToken)
}

private const val SCOPE_REFUSED_FA =
    "این برنامه فقط اجازهٔ پوشهٔ پنهانِ خودش در درایوِ خودتان را می‌خواهد (drive.appdata) و " +
        "درخواستِ دامنهٔ دیگری رد شده است؛ ریال‌خوان هیچ فایل دیگری را نمی‌خواند و " +
        "نمی‌نویسد."

private const val NO_ISSUED_TOKEN_FA =
    "درخواست توکن اجرا شد اما گوگل توکنی برنگرداند؛ پشتیبان‌گیری متوقف می‌شود و هیچ فایلی " +
        "به درایو فرستاده نمی‌شود."

private const val NO_CONSENT_FA =
    "صفحهٔ اجازهٔ گوگل در دسترس نبود؛ برای فعال شدن «ارسال به Drive» یک بار با «ورود با حساب " +
        "گوگل» پیش بروید تا اجازهٔ drive.appdata را بخواهیم."

/**
 * A token that never arrived, with the fault named in Google's own words.
 *
 * `internal` rather than file-private because [com.rialkhan.app.ui.viewmodel.MainViewModel] answers a
 * token phase that threw with this same sentence: the two faults are one state for the user — no
 * token, nothing written to the cloud — and a second wording would be a second promise to keep true.
 */
internal fun authorizeFailedFa(reason: String?): String =
    "توکن Drive از گوگل گرفته نشد: ${reason ?: "خطای ناشناخته"}. " +
        "هیچ فایلی در ابر ساخته یا عوض نشد."

internal const val AUTHORIZE_TIMED_OUT_FA =
    "گوگل تا مهلت معادل ۲۵ ثانیه توکن Drive را نداد؛ پشتیبان‌گیری متوقف شد و هیچ فایلی به " +
        "درایو فرستاده نشد."
