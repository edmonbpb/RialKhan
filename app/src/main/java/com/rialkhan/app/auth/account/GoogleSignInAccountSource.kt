package com.rialkhan.app.auth.account

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.rialkhan.app.BuildConfig
import com.rialkhan.app.auth.GoogleIdentityLauncher
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.userVisibleSignInFailureFa
import kotlinx.coroutines.CancellationException

/**
 * docs/contracts/account-lane-contract.md — the Google door of the account lane: the system picker, the
 * five claim checks of [GoogleClaimChecks], and then the Firebase exchange.
 *
 * This file is the lane's only importer of the `googleid` classes. It owns the request — `GetGoogleIdOption`
 * with the web client id as its server client id and a fresh nonce — and it owns the decision that the
 * token Google returns is the token this app asked for. It does NOT own the Firebase session: the id token
 * it has just judged is handed to [GoogleIdTokenExchange], which in the app is `GoogleSignInLauncher`'s own
 * Firebase step, so the class that imports `com.google.firebase.*` stays the one class that always did.
 *
 * The order is the contract's, and it is the whole point of this file:
 *  1. a token comes back from the picker;
 *  2. its five claims are read off the device and judged ([judgeGoogleToken]) — expiry, audience, issuer,
 *     nonce, and a non-empty address;
 *  3. only a token that passed all five is exchanged, by the very exchange seam, for a session.
 * A token that fails any check is refused here and never reaches the exchange, so the socket is opened for
 * exactly the tokens this app can account for.
 *
 * The signature is NOT verified on the device: [judgeGoogleToken]'s own KDoc says so, and no line here or
 * there pretends otherwise. What a device cannot check is left to the service that already validates the
 * credential on the exchange step.
 *
 * The client id comes from `BuildConfig.GOOGLE_WEB_CLIENT_ID`, which `app/build.gradle.kts` fills from the
 * same `app/google-services.json` that generates `R.string.default_web_client_id` for `GoogleSignInLauncher`
 * — one file configures both Google doors, so they cannot speak for different clients. It is read through an
 * injected provider so a JVM test can hand over a value without a device, and a blank one disables the door
 * before the first tap: [isConfigured] is false and the caller keeps the button disabled with its reason,
 * rather than letting the person tap a button that cannot answer.
 *
 * Nothing here throws: a provider that cannot answer, a payload that cannot be parsed, and a person who
 * backs out all leave as a [GoogleIdentityOutcome], never as an exception inside a composable.
 */
class GoogleSignInAccountSource(
    private val exchange: GoogleIdTokenExchange,
    private val webClientIdProvider: () -> String? = { runCatching { BuildConfig.GOOGLE_WEB_CLIENT_ID }.getOrNull() },
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) : GoogleIdentityLauncher {

    /** False while no sign-in can be attempted, so the button is shown disabled with its reason. */
    override val isConfigured: Boolean get() = safeClientId() != null

    override suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome {
        if (activity == null) return GoogleIdentityOutcome.Failed(NO_HOST_FA)
        val clientId = safeClientId() ?: return GoogleIdentityOutcome.NotConfigured

        // One nonce per request, minted here and judged against the token a moment later: a token that
        // answers a previous request, or somebody else's, carries a different nonce and is refused.
        val nonce = freshGoogleNonce()

        val answer = runCatching {
            CredentialManager.create(activity).getCredential(activity, pickerRequest(clientId, nonce))
        }
        val failure = answer.exceptionOrNull()
        // A cancelled caller stays cancelled, exactly as `GoogleSignInLauncher` decides it at its own
        // `CancellationException` re-throw: the screen that walked away is not a fault to report.
        if (failure is CancellationException) throw failure

        if (failure is GetCredentialCancellationException) return GoogleIdentityOutcome.Cancelled
        if (failure != null) {
            // The failure is described by its TYPE, not by its text: measured on the owner's handset on
            // 2026-11-05, a provider that never answered came back as «No credentials available» — the
            // same words a genuine miss uses — while the device held two Google accounts. So the type is
            // read first, and the library's own sentence is kept beside this lane's wording as a witness.
            return GoogleIdentityOutcome.Failed(
                googleDoorFailureFa(
                    type = (failure as? GetCredentialException)?.type,
                    rawReason = failure.suppliedGoogleReason(),
                ),
            )
        }

        val idToken = answer.getOrNull()?.let(::idTokenOf)
            ?: return GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA)

        // The five checks, before any socket: a token this app cannot account for is not exchanged.
        when (val judge = judgeGoogleToken(idToken, nonce, clientId, nowSeconds())) {
            is GoogleClaimCheck.Rejected -> return GoogleIdentityOutcome.Failed(judge.messageFa)
            GoogleClaimCheck.Ok -> Unit
        }

        // The judged token, handed to the one thing that can build a session from it. Its answer is passed
        // through unchanged: this file may refuse a token, it may not manufacture a session.
        return exchange.exchange(idToken)
    }

    /**
     * The one option the request may carry: Google's account chooser, asked for an id token for [clientId],
     * with [nonce] stamped into it.
     *
     * `filterByAuthorizedAccounts = false` on purpose: this door is both sign-in and registration, so the
     * page must be able to offer an address this app has never seen. `autoSelectEnabled = false` so the
     * person always sees and chooses — a silent pick is not something this screen promised, and the choice
     * is what the rest of the UI reports back.
     */
    private fun pickerRequest(clientId: String, nonce: String): GetCredentialRequest =
        GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setServerClientId(clientId)
                    .setNonce(nonce)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build(),
            )
            .build()

    /**
     * The id token the payload carries, or null when it carries none. [GoogleIdTokenCredential.createFrom]
     * throws for a payload with no token field; catching that here is what keeps "no token" a refusal
     * instead of a parse failure escaping as a crash.
     */
    private fun idTokenOf(response: GetCredentialResponse): String? = runCatching {
        GoogleIdTokenCredential.createFrom(response.credential.data).idToken
    }.getOrNull()

    /** The client id, read safely: no configuration means none, never a crash. */
    private fun safeClientId(): String? =
        runCatching { webClientIdProvider() }.getOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * The one thing this lane needs from the Firebase door: turn a judged Google id token into a session.
 *
 * It is an interface rather than a direct reference so this file imports no `com.google.firebase.*` — the
 * contract's rule that a JVM test may compile the whole lane without Firebase on the classpath. In the app
 * the implementation is `GoogleSignInLauncher.exchangeIdToken`, which is the same Firebase step that class
 * already ran for the picker route, so the exchange has one owner and this file only decides WHEN it may
 * be asked.
 *
 * Public, like the lane's other seam types ([AccountGateway] and `GoogleIdentityLauncher`), so whichever
 * wave wires the door can name the type it injects; the classes that CARRY the lane's rules stay `internal`.
 */
fun interface GoogleIdTokenExchange {
    suspend fun exchange(idToken: String): GoogleIdentityOutcome
}

/** The provider's own words, filtered by the existing rule so a page of markup never becomes prose. */
private fun Throwable.suppliedGoogleReason(): String =
    userVisibleSignInFailureFa(localizedMessage ?: message)

/** The picker cannot launch without a host Activity, so no request can be answered. */
private const val NO_HOST_FA =
    "صفحهٔ انتخاب حساب گوگل میزبان ندارد و باز نمی‌شود؛ بدون میزبان هیچ نشستی ساخته نمی‌شود."

/** Google answered with a payload that carried no id token, so nothing can be judged or exchanged. */
private const val NO_ID_TOKEN_FA =
    "گوگل هیچ توکن شناسایی برنگرداند؛ بدون توکن نه ادعایی خوانده می‌شود و نه نشستی ساخته می‌شود."
