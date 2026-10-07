package com.rialkhan.app.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.rialkhan.app.R
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * PRD.md §4.5 — the real Google door: the system picker, then a Firebase session for the address
 * Google actually vouched for.
 *
 * The picker is one suspending call. [requestIdentity] asks Credential Manager for an id token and
 * hands it to [withFirebaseSession]; no Activity result is involved, so there is no handoff slot and no
 * host that has to route a result back — the coroutine sits inside the picker's own page
 * (`credentials-play-services-auth` starts its `HiddenActivity` from the Context passed in) and ends
 * when that page ends. Dismissing the page arrives here as [GetCredentialCancellationException], which
 * is [GoogleIdentityOutcome.Cancelled] and not a fault, so nothing waits on a timeout the person could
 * run past.
 *
 * Nothing here fabricates an identity: [GoogleIdentityOutcome.SignedIn] comes back only after
 * Firebase accepted the credential **and** named an address for it. The address is read off the Firebase
 * user, not off the picker's account object: measured in `googleid:1.1.1`, `GoogleIdTokenCredential`
 * exposes `getId`, `getIdToken`, `getDisplayName`, `getGivenName`, `getFamilyName`, `getPhoneNumber` and
 * `getProfilePictureUri` and has no e-mail getter at all. So the address the gate stores is the one
 * Firebase decoded out of the token it just validated — the same field the previous build preferred when
 * it had both. A payload with no id token, a token with no bytes in it and a refused session all end as
 * [GoogleIdentityOutcome.Failed], and the gate stays shut.
 *
 * An address is still only identity. The `drive.appdata` token is a separate question, which
 * [GoogleDriveTokenSource] asks — that is why [GoogleIdentityOutcome.SignedIn] unlocks the app and
 * buys no backup on its own.
 *
 * T-37 / T-38 — what still runs on the deprecated classes, and why it stays there:
 *  - [revokeGrants] and [signOut] call `GoogleSignIn` through [signInOptions]. Credential Manager has no
 *    revocation twin: `credentials:1.5.0` exposes `getCredential`, `prepareGetCredential`,
 *    `createCredential`, `clearCredentialState` and `createSettingsPendingIntent`, and none of them
 *    withdraws an OAuth grant. And a device that signed in through `GoogleSignIn` before this change
 *    holds its record in the legacy client, which `clearCredentialState` cannot erase. See [revokeGrants]
 *    and [signOut] for what each of those costs.
 *  - the `drive.appdata` grant no longer rides on sign-in, and that is a measured fact rather than a
 *    hope: `GetSignInWithGoogleOption.Builder` takes the server client id and its only other setters are
 *    `setHostedDomainFilter` and `setNonce` — there is no scope parameter to ask with. The scope is asked
 *    where it is spent instead: [GoogleDriveTokenSource] names `DriveBackupProtocol.APP_DATA_SCOPE` on
 *    the `authorize()` call itself (auth/GoogleDriveTokenSource.kt:124), a missing grant comes back as a
 *    resolution that becomes [GoogleDriveTokenSource.TokenRequest.NeedsConsent]
 *    (auth/GoogleDriveTokenSource.kt:112-116), `MainViewModel.pushBackupToDrive` publishes that
 *    consent (ui/viewmodel/MainViewModel.kt:912-921) and the settings screen starts it with a
 *    `StartIntentSenderForResult` (ui/screens/SettingsScreen.kt:691-694). A backup therefore never runs on
 *    a scope the app did not get: until the person answers that page, the engine gets a null token and
 *    reports [SyncOutcome.Skipped].
 *  - `minSdk 24` still holds, because every Credential Manager call here sits inside `runCatching`: a
 *    handset whose provider cannot answer gets [GoogleIdentityOutcome.Failed] carrying the provider's own
 *    reason, never a crash.
 */
class GoogleSignInLauncher(
    context: Context,
    private val webClientIdProvider: () -> String? = { safeWebClientId(context) },
) : GoogleIdentityLauncher {

    private val appContext = context.applicationContext

    /**
     * True only when a web client id is really readable. `GetSignInWithGoogleOption` is built with it as
     * its server client id, so without one no sign-in can even be attempted and the screen keeps showing
     * [GoogleIdentityOutcome.NotConfigured] wording.
     */
    override val isConfigured: Boolean get() = isIdentityConfigured(webClientId())

    /**
     * T-38 — take the app's grants back to Google so the next request cannot be answered from cache.
     *
     * `AuthorizationClient` in play-services-auth 21.1.1 exposes only `authorize()`: no cache clear,
     * no force-consent flag. When Drive refuses a cached token with 403, the only way to make Google
     * ask the person again is to revoke what the app holds. That signs this device out of the
     * remembered account, which is why the settings screen says so instead of doing it quietly.
     *
     * T-37 — Credential Manager is not a twin for this call. The `CredentialManager` in the cached
     * `credentials:1.5.0` has five operations and none of them revokes: `getCredential`,
     * `prepareGetCredential`, `createCredential`, `clearCredentialState`, `createSettingsPendingIntent`.
     * `clearCredentialState` forgets what the *app's own* credential store holds; it does not go back to
     * Google and withdraw an OAuth grant, which is the only thing that makes Google ask again. So the
     * legacy `revokeAccess()` below stays, deprecated and suppressed: replacing it with a call that does
     * something else would make the 403 recovery look fixed while the grant is still in Google's hands.
     */
    suspend fun revokeGrants() {
        val clientId = webClientId() ?: return
        runCatching { GoogleSignIn.getClient(appContext, signInOptions(clientId)).revokeAccess().awaitResult() }
    }

    /**
     * Runs the picker and returns the outcome it produces, as one suspending call.
     *
     * The request is built inside the `runCatching` on purpose: a provider that cannot answer, a
     * service version this handset does not carry, and a payload that cannot be parsed all leave here as
     * [GoogleIdentityOutcome.Failed] with the provider's own words, and never as an exception in a
     * composable.
     */
    override suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome {
        if (activity == null) return GoogleIdentityOutcome.Failed(NO_HOST_FA)
        val clientId = webClientId() ?: return GoogleIdentityOutcome.NotConfigured

        val answer = runCatching {
            CredentialManager.create(activity).getCredential(activity, pickerRequest(clientId))
        }
        val failure = answer.exceptionOrNull()
        // A cancelled caller stays cancelled, the way GoogleDriveTokenSource.request decides it
        // (auth/GoogleDriveTokenSource.kt:93-94): the screen that walked away from this coroutine is not
        // a fault the provider reported, and reporting it as one would show a Persian error nobody caused.
        if (failure is CancellationException) throw failure
        return when (
            val payload = payloadFromCredential(
                idToken = answer.getOrNull()?.let(::idTokenOf),
                isCancellation = failure is GetCredentialCancellationException,
                errorMessage = failure?.suppliedReason(),
            )
        ) {
            is CredentialPayload.Ended -> payload.outcome
            // Only an address Firebase itself accepted may unlock the app.
            is CredentialPayload.Exchangeable -> withFirebaseSession(
                googleEmail = null,
                idToken = payload.idToken,
            )
        }
    }

    /**
     * The one option the request may carry: `credentials-play-services-auth` rejects a request whose
     * options are not exactly one `GetSignInWithGoogleOption` ("GetSignInWithGoogleOption cannot be
     * combined with other options."), so no password or passkey option is ever added beside it, and no
     * `filterByAuthorizedAccounts` flag exists on this option — the page it shows is Google's own account
     * chooser, which offers an address this app has never seen.
     */
    private fun pickerRequest(webClientId: String): GetCredentialRequest =
        GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()

    /**
     * The id token the payload carries, or null when it carries none. The read is googleid's own
     * [GoogleIdTokenCredential.createFrom], which throws for a payload with no token field; catching it
     * here is what keeps "no token" and "a token with bytes in it" the two states [payloadFromCredential]
     * decides on, instead of a parse failure escaping as a crash.
     */
    private fun idTokenOf(response: GetCredentialResponse): String? = runCatching {
        GoogleIdTokenCredential.createFrom(response.credential.data).idToken
    }.getOrNull()

    /**
     * Drops the Firebase session and both local records of the account this device can hold.
     *
     * `revokeAccess` is not called: logging out ends this session, it does not withdraw the OAuth
     * grant the user gave this app, which a later sign-in would then have to ask for again.
     * Never throws — signing out of nothing is not a fault worth reporting.
     *
     * T-37 — the Credential Manager step is *added beside* the legacy one, not instead of it, and the
     * reason is a measurement rather than a hedge: this door has only ever signed in through
     * `GoogleSignIn`, so the record the picker reads back on the next tap is the legacy client's.
     * `clearCredentialState` erases the credential store of whichever provider answers (the framework
     * provider on a new enough device, per `CredentialProviderFactory.getBestAvailableProvider`), and
     * whether that provider holds anything for this app at all is what no JVM test here can see — the
     * phone is the only witness. Dropping the legacy step would therefore have been the silent loss of
     * «the picker no longer remembers the address», which is exactly what a logout promises.
     */
    @Suppress("DEPRECATION") // the legacy record clear above; the class comment says why it stays
    suspend fun signOut() {
        runCatching { FirebaseAuth.getInstance().signOut() }
        // Bounded, because a logout that never finishes is as stuck as one that throws.
        runCatching {
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) {
                CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
            }
        }
        runCatching {
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) {
                val options = webClientId()?.let(::signInOptions) ?: GoogleSignInOptions.DEFAULT_SIGN_IN
                GoogleSignIn.getClient(appContext, options).signOut().awaitResult()
            }
        }
    }

    /** The exchange this class exists for: Google's id token in, a Firebase user out. */
    private suspend fun withFirebaseSession(
        googleEmail: String?,
        idToken: String?,
    ): GoogleIdentityOutcome {
        // The gate [payloadFromCredential] just ran, run again here because this is the line that opens
        // the socket: an empty credential must never be sent to Firebase from any caller.
        val token = (idTokenExchange(idToken) as? IdTokenExchange.With)?.idToken
            ?: return GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA)
        // Bounded: this is one socket to Google, and a blocked network must free the screen rather
        // than leave it spinning on a spinner for a session that is never coming.
        val session = runCatching {
            withTimeoutOrNull(FIREBASE_WAIT_MS) {
                FirebaseAuth.getInstance()
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .awaitResult()
            }
        }
        val user = session.getOrNull()?.user
        if (user == null) {
            val error = session.exceptionOrNull()
            return GoogleIdentityOutcome.Failed(
                if (error == null) FIREBASE_TIMED_OUT_FA else firebaseFailedFa(error.suppliedReason()),
            )
        }
        // The address is Firebase's, never the caller's guess: Credential Manager's payload carries no
        // e-mail field at all (the class comment cites the measured getter list), so on the picker route
        // `googleEmail` is null and this is the only source. A session that names no address cannot be
        // stored as an account, so it is refused rather than recorded under a blank one.
        val address = user.email?.takeIf { it.isNotBlank() } ?: googleEmail?.takeIf { it.isNotBlank() }
            ?: return GoogleIdentityOutcome.Failed(NO_EMAIL_FROM_GOOGLE_FA)
        return GoogleIdentityOutcome.SignedIn(address)
    }

    @Suppress("DEPRECATION") // legacy path kept on purpose; see the class comment
    private fun signInOptions(webClientId: String): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            // The app-data scope is named here because `revokeAccess()` acts on the scopes of the client
            // built with these options: dropping it would leave [revokeGrants] revoking less than the app
            // holds. It buys no consent on the picker route any more — the class comment says where the
            // scope is asked for now.
            .requestScopes(Scope(DriveBackupProtocol.APP_DATA_SCOPE))
            .requestEmail()
            .build()

    /** Reads the id the `com.google.gms.google-services` plugin generates, or null when it is absent. */
    private fun webClientId(): String? = runCatching { webClientIdProvider() }.getOrNull()

    private companion object {
        /** The one socket to Firebase, bounded so a blocked network cannot hold the screen open. */
        const val FIREBASE_WAIT_MS = 25_000L

        /** Signing out is cleanup; waiting forever on the local record would be worse than moving on. */
        const val SIGN_OUT_WAIT_MS = 10_000L
    }
}

/**
 * Whether a web client id is usable. Top-level and Android-free, so the «this door cannot open yet»
 * rule behind [GoogleSignInLauncher.isConfigured] is testable without a Context.
 */
internal fun isIdentityConfigured(webClientId: String?): Boolean = !webClientId.isNullOrBlank()

/**
 * The one mapping from a picker result to an outcome, with no Android in it.
 *
 * The order is the honest one: a cancellation is the person's own choice and outranks every other
 * reading of the same data; Google's own text is kept inside [GoogleIdentityOutcome.Failed] rather
 * than rephrased, because a reason the app invented is not a reason. An address becomes
 * [GoogleIdentityOutcome.SignedIn] only together with an id token — without one Firebase cannot be
 * reached at all, and nothing may unlock. The token rule itself is [idTokenExchange]'s, not this
 * function's, because the socket boundary has to run the same one.
 */
internal fun mapSignInResult(
    email: String?,
    idToken: String?,
    isCancellation: Boolean,
    errorMessage: String?,
): GoogleIdentityOutcome = when {
    isCancellation -> GoogleIdentityOutcome.Cancelled
    !errorMessage.isNullOrBlank() -> GoogleIdentityOutcome.Failed(errorMessage)
    email.isNullOrBlank() -> GoogleIdentityOutcome.Failed(NO_EMAIL_FROM_GOOGLE_FA)
    idTokenExchange(idToken) is IdTokenExchange.Missing -> GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA)
    else -> GoogleIdentityOutcome.SignedIn(email)
}

/** What the Credential Manager payload may be used for, decided before any socket is opened. */
internal sealed class CredentialPayload {

    /** Google handed over an id token with bytes in it, so Firebase may be asked for a session. */
    data class Exchangeable(val idToken: String) : CredentialPayload()

    /** Nothing may be exchanged; this is the outcome the screen shows. */
    data class Ended(val outcome: GoogleIdentityOutcome) : CredentialPayload()
}

/**
 * The picker's payload, reduced to a decision, with no Android and no socket in it.
 *
 * It is [mapSignInResult] minus the address rule, and the address rule is the part that genuinely moved:
 * `GoogleIdTokenCredential` carries no e-mail field, so no payload can be asked for one and an outcome
 * naming one would be invented here. The order otherwise matches it exactly — the person backing out
 * outranks every other reading of the same answer (Credential Manager reports a dismissed page as a
 * cancellation *with* a message, so checking the message first would turn a choice into a fault), Google's
 * own text is kept rather than rephrased, and a token with no bytes in it is treated as absent because
 * there is then nothing to exchange. The token rule itself stays [idTokenExchange]'s, so the two
 * boundaries cannot drift apart.
 */
internal fun payloadFromCredential(
    idToken: String?,
    isCancellation: Boolean,
    errorMessage: String?,
): CredentialPayload = when {
    isCancellation -> CredentialPayload.Ended(GoogleIdentityOutcome.Cancelled)
    !errorMessage.isNullOrBlank() -> CredentialPayload.Ended(GoogleIdentityOutcome.Failed(errorMessage))
    else -> when (val token = idTokenExchange(idToken)) {
        is IdTokenExchange.With -> CredentialPayload.Exchangeable(token.idToken)
        is IdTokenExchange.Missing -> CredentialPayload.Ended(
            GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA),
        )
    }
}

/** What the door may do with the id token Google handed over. */
internal sealed class IdTokenExchange {

    /** A token with bytes in it, handed on unchanged: the only state that buys a Firebase session. */
    data class With(val idToken: String) : IdTokenExchange()

    /** Null or blank — there is nothing to exchange, and the gate stays shut. */
    data object Missing : IdTokenExchange()
}

/**
 * The whole rule for "is this id token something Firebase may be asked with", owned once because two
 * boundaries need it: [mapSignInResult] uses it to refuse the *claim*, and
 * [GoogleSignInLauncher.withFirebaseSession] uses it to refuse the *socket*. A rule written twice here
 * is a rule that drifts into "the claim is refused but the socket is opened anyway" — which is the one
 * shape of this door that could send an empty credential to Google.
 *
 * Blank means absent, and nothing else is judged: a present token is passed through byte for byte.
 * This class has no witness for what a valid Google id token looks like — no length, no dot count, no
 * prefix is asserted anywhere in this repo — and refusing a real token on an invented shape would turn
 * a working sign-in into a Persian error message about a token the person was just given.
 *
 * Unproven without a handset, and deliberately so: whether the picker ever reports an account whose
 * token field is blank. The refusal is written for the outcome, not for a case measured on a device.
 */
internal fun idTokenExchange(idToken: String?): IdTokenExchange =
    idToken?.takeIf { it.isNotBlank() }?.let(IdTokenExchange::With) ?: IdTokenExchange.Missing

/** The generated resource, read safely: no `google-services.json` means no id, not a crash. */
private fun safeWebClientId(context: Context): String? = runCatching {
    context.applicationContext.getString(R.string.default_web_client_id)
}.getOrNull()?.takeIf { it.isNotBlank() }

/**
 * A `Task` as a suspending call, kept inside this lane rather than in a shared utility: these two
 * auth classes are the only places the Tasks API is crossed, so the helper cannot drift away from
 * them or be changed under a caller that never asked for it.
 */
internal suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result -> continuation.resume(result) }
    addOnFailureListener { failure -> continuation.resumeWithException(failure) }
}

private const val NO_HOST_FA =
    "صفحهٔ میزبان در دسترس نیست؛ انتخاب حساب گوگل به یک Activity نیاز دارد و هیچ نشستی ساخته نشد."

private const val NO_EMAIL_FROM_GOOGLE_FA =
    "گوگل هیچ نشانی ایمیلی تأییدشده برنگرداند؛ بدون نشانی که راستی‌آزمایی شده باشد چیزی باز " +
        "نمی‌شود."

/** The text Google supplied for an error, or the honest label when it supplied none. */
private fun Throwable.suppliedReason(): String = localizedMessage ?: message ?: "خطای ناشناخته"

/** Firebase refusing a credential Google handed over is a real fault, and it must read as one. */
private fun firebaseFailedFa(reason: String): String =
    "هویت گوگل تأیید شد اما نشست فایربیس ساخته نشد: $reason. " +
        "هیچ چیزی باز نشده است، چون هیچ نشستی وجود ندارد."

/** Google answered with an account but no id token, so no Firebase session can be built from it. */
private const val NO_ID_TOKEN_FA =
    "گوگل نشانی ایمیل را داد اما توکن شناسایی را نداد؛ بدون آن فایربیس نشستی نمی‌سازد و " +
        "برنامه قفل می‌ماند."

/** The credential was in hand and the socket to Firebase was not answered; nothing may unlock. */
private const val FIREBASE_TIMED_OUT_FA =
    "نشست فایربیس در مهلت معادل ۲۵ ثانیه ساخته نشد؛ معمولاً دلیلش قطع بودن اینترنت یا " +
        "بسته بودن مسیر گوگل است. برنامه باز نشده است، چون نشستی تأیید نشده است."
