package com.rialkhan.app.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.rialkhan.app.R
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * PRD.md §4.5 — the real Google door: the system picker, then a Firebase session for the address
 * Google actually vouched for.
 *
 * Two halves, because the picker is an Activity result and a coroutine must not sit waiting on one:
 *  - [signInIntent] gives the screen something to launch through `rememberLauncherForActivityResult`,
 *    and [finishSignIn] turns the returned [Intent] into a [GoogleIdentityOutcome].
 *  - [requestIdentity] is the same flow as one call, for a caller that would rather not wire the
 *    result itself. It starts the picker and waits for [finishSignIn] to hand the answer over; a
 *    result that never arrives is reported as a failure, never as a session.
 *
 * Nothing here fabricates an identity: [GoogleIdentityOutcome.SignedIn] comes back only after a
 * non-blank email arrived from Google **and** Firebase accepted the credential. A blank address, a
 * missing id token or a refused session all end as [GoogleIdentityOutcome.Failed] or
 * [GoogleIdentityOutcome.Cancelled], and the gate stays shut.
 *
 * An address is still only identity. The `drive.appdata` token is a separate question, which
 * [GoogleDriveTokenSource] asks — that is why [GoogleIdentityOutcome.SignedIn] unlocks the app and
 * buys no backup on its own.
 *
 * `GoogleSignIn` is deprecated upstream in favour of Credential Manager, and it is used here
 * deliberately: one consent from this class grants both the id token Firebase needs and the
 * `drive.appdata` scope, without adding a library beyond `play-services-auth`.
 */
class GoogleSignInLauncher(
    context: Context,
    private val webClientIdProvider: () -> String? = { safeWebClientId(context) },
) : GoogleIdentityLauncher {

    private val appContext = context.applicationContext

    /** One open picker at a time: the slot is taken while the account page is on screen. */
    private val pickerHandoff = AtomicReference<CompletableDeferred<GoogleIdentityOutcome>?>(null)

    /**
     * True only when a web client id is really readable. `requestIdToken` needs it, so without one no
     * sign-in can even be attempted and the screen keeps showing [GoogleIdentityOutcome.NotConfigured]
     * wording.
     */
    override val isConfigured: Boolean get() = isIdentityConfigured(webClientId())

    /** The picker Intent, or null while no web client id exists or the client could not be built. */
    @Suppress("DEPRECATION") // legacy path kept on purpose; see the class comment
    fun signInIntent(): Intent? = webClientId()?.let { clientId ->
        runCatching { GoogleSignIn.getClient(appContext, signInOptions(clientId)).signInIntent }
            .getOrNull()
    }

    /**
     * T-38 — take the app's grants back to Google so the next request cannot be answered from cache.
     *
     * `AuthorizationClient` in play-services-auth 21.1.1 exposes only `authorize()`: no cache clear,
     * no force-consent flag. When Drive refuses a cached token with 403, the only way to make Google
     * ask the person again is to revoke what the app holds. That signs this device out of the
     * remembered account, which is why the settings screen says so instead of doing it quietly.
     */
    suspend fun revokeGrants() {
        val clientId = webClientId() ?: return
        runCatching { GoogleSignIn.getClient(appContext, signInOptions(clientId)).revokeAccess().awaitResult() }
    }

    /**
     * Starts the picker and returns the outcome it produces.
     *
     * Prefer [signInIntent] plus [finishSignIn]: this call needs `startActivityForResult`, which the
     * platform deprecated, and it depends on the host routing its result back here.
     */
    @Suppress("DEPRECATION") // startActivityForResult, and the sign-in classes reached through it
    override suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome {
        if (activity == null) return GoogleIdentityOutcome.Failed(NO_HOST_FA)
        if (!isConfigured) return GoogleIdentityOutcome.NotConfigured
        val intent = signInIntent() ?: return GoogleIdentityOutcome.Failed(PICKER_UNAVAILABLE_FA)

        val handoff = CompletableDeferred<GoogleIdentityOutcome>()
        if (!pickerHandoff.compareAndSet(null, handoff)) {
            return GoogleIdentityOutcome.Failed(SIGN_IN_BUSY_FA)
        }
        val started = runCatching { activity.startActivityForResult(intent, REQUEST_SIGN_IN) }.isSuccess
        if (!started) {
            pickerHandoff.set(null)
            return GoogleIdentityOutcome.Failed(PICKER_START_FAILED_FA)
        }
        return try {
            withTimeoutOrNull(PICKER_WAIT_MS) { handoff.await() }
                ?: GoogleIdentityOutcome.Failed(NO_PICKER_RESULT_FA)
        } finally {
            pickerHandoff.set(null)
        }
    }

    /**
     * Converts the picker's result [data] and releases a [requestIdentity] call that is waiting.
     *
     * A null Intent means nothing came back from the account page. That is a choice the person made,
     * so it is [GoogleIdentityOutcome.Cancelled] and never a signed-in state.
     */
    suspend fun finishSignIn(data: Intent?): GoogleIdentityOutcome {
        val outcome = runCatching { outcomeFromIntent(data) }
            .getOrElse { GoogleIdentityOutcome.Failed(unexpectedFa(it)) }
        pickerHandoff.get()?.complete(outcome)
        return outcome
    }

    /**
     * Drops the Firebase session and the picker's local record of the account.
     *
     * `revokeAccess` is not called: logging out ends this session, it does not withdraw the OAuth
     * grant the user gave this app, which a later sign-in would then have to ask for again.
     * Never throws — signing out of nothing is not a fault worth reporting.
     */
    @Suppress("DEPRECATION") // legacy path kept on purpose; see the class comment
    suspend fun signOut() {
        runCatching { FirebaseAuth.getInstance().signOut() }
        // Bounded, because a logout that never finishes is as stuck as one that throws.
        runCatching {
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) {
                val options = webClientId()?.let(::signInOptions) ?: GoogleSignInOptions.DEFAULT_SIGN_IN
                GoogleSignIn.getClient(appContext, options).signOut().awaitResult()
            }
        }
    }

    @Suppress("DEPRECATION") // GoogleSignInAccount is part of the legacy path
    private suspend fun outcomeFromIntent(data: Intent?): GoogleIdentityOutcome {
        if (data == null) return GoogleIdentityOutcome.Cancelled
        val account = runCatching { signedInAccount(data) }
        return mapSignInResult(
            email = account.getOrNull()?.email,
            idToken = account.getOrNull()?.idToken,
            isCancellation = account.canceled(),
            errorMessage = account.exceptionOrNull()?.let { it.localizedMessage ?: it.message },
        ).let { preliminary ->
            // Only an address Firebase itself accepted may unlock the app.
            if (preliminary !is GoogleIdentityOutcome.SignedIn) preliminary
            else withFirebaseSession(preliminary.email, account.getOrNull())
        }
    }

    @Suppress("DEPRECATION") // legacy path kept on purpose; see the class comment
    private suspend fun signedInAccount(data: Intent): GoogleSignInAccount =
        GoogleSignIn.getSignedInAccountFromIntent(data).awaitResult()

    /** The exchange this class exists for: Google's id token in, a Firebase user out. */
    @Suppress("DEPRECATION") // GoogleSignInAccount is part of the legacy path
    private suspend fun withFirebaseSession(
        googleEmail: String,
        account: GoogleSignInAccount?,
    ): GoogleIdentityOutcome {
        val idToken = account?.idToken
        if (idToken.isNullOrBlank()) return GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA)
        // Bounded: this is one socket to Google, and a blocked network must free the screen rather
        // than leave it spinning on a spinner for a session that is never coming.
        val session = runCatching {
            withTimeoutOrNull(FIREBASE_WAIT_MS) {
                FirebaseAuth.getInstance()
                    .signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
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
        // Firebase's own address wins when it carries one: it is what the live session really holds.
        return GoogleIdentityOutcome.SignedIn(user.email?.takeIf { it.isNotBlank() } ?: googleEmail)
    }

    @Suppress("DEPRECATION") // legacy path kept on purpose; see the class comment
    private fun signInOptions(webClientId: String): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            // Asking for the app-data scope here means one consent covers identity and backup, so the
            // person is never asked twice for the same permission.
            .requestScopes(Scope(DriveBackupProtocol.APP_DATA_SCOPE))
            .requestEmail()
            .build()

    /** Reads the id the `com.google.gms.google-services` plugin generates, or null when it is absent. */
    private fun webClientId(): String? = runCatching { webClientIdProvider() }.getOrNull()

    private companion object {
        /** The request code the host sees in `onActivityResult`; the two-step path ignores it. */
        const val REQUEST_SIGN_IN = 0x2911

        /** How long a picker the person may still be choosing inside is worth waiting for. */
        const val PICKER_WAIT_MS = 180_000L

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
 * reached at all, and nothing may unlock.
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
    idToken.isNullOrBlank() -> GoogleIdentityOutcome.Failed(NO_ID_TOKEN_FA)
    else -> GoogleIdentityOutcome.SignedIn(email)
}

/** True when the picker reported the person backing out rather than an error they did not cause. */
private fun Result<*>.canceled(): Boolean =
    (exceptionOrNull() as? ApiException)?.statusCode == CommonStatusCodes.CANCELED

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

private const val PICKER_UNAVAILABLE_FA =
    "صفحهٔ انتخاب حساب گوگل ساخته نشد؛ نه نشستی ساخته شد و هیچ داده‌ای به گوگل فرستاده نشد."

private const val PICKER_START_FAILED_FA =
    "صفحهٔ انتخاب حساب باز نشد؛ هیچ نشستی ساخته نشد. دوباره امتحان کنید."

private const val NO_PICKER_RESULT_FA =
    "نتیجهٔ انتخاب حساب به برنامه نرسید، پس هیچ نشستی ساخته نشد. اگر صفحهٔ گوگل را بستید، " +
        "دوباره وارد شوید."

private const val SIGN_IN_BUSY_FA =
    "یک درخواست ورود از پیش باز است؛ تا آن بسته نشود درخواست دومی فرستاده نمی‌شود."

private const val NO_EMAIL_FROM_GOOGLE_FA =
    "گوگل هیچ نشانی ایمیلی تأییدشده برنگرداند؛ بدون نشانی که راستی‌آزمایی شده باشد چیزی باز " +
        "نمی‌شود."

/** The text Google supplied for an error, or the honest label when it supplied none. */
private fun Throwable.suppliedReason(): String = localizedMessage ?: message ?: "خطای ناشناخته"

/** Firebase refusing a credential Google handed over is a real fault, and it must read as one. */
private fun firebaseFailedFa(reason: String): String =
    "هویت گوگل تأیید شد اما نشست فایربیس ساخته نشد: $reason. " +
        "هیچ چیزی باز نشده است، چون هیچ نشستی وجود ندارد."

private fun unexpectedFa(error: Throwable): String =
    "درخواست حساب گوگل کامل نشد: ${error.suppliedReason()}"

/** Google answered with an account but no id token, so no Firebase session can be built from it. */
private const val NO_ID_TOKEN_FA =
    "گوگل نشانی ایمیل را داد اما توکن شناسایی را نداد؛ بدون آن فایربیس نشستی نمی‌سازد و " +
        "برنامه قفل می‌ماند."

/** The credential was in hand and the socket to Firebase was not answered; nothing may unlock. */
private const val FIREBASE_TIMED_OUT_FA =
    "نشست فایربیس در مهلت معادل ۲۵ ثانیه ساخته نشد؛ معمولاً دلیلش قطع بودن اینترنت یا " +
        "بسته بودن مسیر گوگل است. برنامه باز نشده است، چون نشستی تأیید نشده است."
