package com.rialkhan.app.auth.account

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.rialkhan.app.auth.awaitResult
import com.rialkhan.app.auth.suppliedReason
import kotlinx.coroutines.CancellationException

/**
 * docs/contracts/account-lane-contract.md — THE ONLY FILE IN THIS LANE THAT MAY IMPORT FIREBASE.
 *
 * Every other file in `auth/account/`, in `ui/account/` and in the screens reads [AccountGateway] and
 * never `com.google.firebase.*`, so the lane's *rules* stay readable from a JVM test with no service.
 * The rules themselves are pure top-level functions in this file and in `AccountValidation.kt`, and this
 * class is a thin wrapper that extracts two things from the SDK and hands them on:
 *
 *  - the service's ERROR CODE, as a plain string ([authErrorCode]), which the wording rule consumes;
 *  - the user's own verification flag and the session's two fields, which the session rules consume.
 *
 * Every crossing is wrapped, so nothing here throws for a reason the contract says must never throw: a
 * package with no `google-services.json` answers [AccountState.Unavailable] from every call, exactly the
 * way `GoogleSignInLauncher` answers `NotConfigured`.
 *
 * The wording is NOT decided by exception type, and that is measured rather than stylistic: in
 * `firebase-auth:24.2.0`, `FirebaseAuthWeakPasswordException` is a SUBCLASS of
 * `FirebaseAuthInvalidCredentialsException`, so a type-ordered `when` would swallow the weak-password
 * answer under the generic refusal. Each exception publishes its own distinct `errorCode` string, so the
 * code is the honest key and a plain value a JVM test can pin.
 */
class FirebaseAccountGateway : AccountGateway {

    /**
     * True only when Firebase really answered. `FirebaseApp.getInstance()` throws when the package was
     * built without `google-services.json`; catching that here is what keeps the whole lane from
     * throwing for a reason the contract says must never throw.
     */
    override val isAvailable: Boolean
        get() = runCatching { FirebaseApp.getInstance(); FirebaseAuth.getInstance() }.isSuccess

    override suspend fun register(email: String, password: String): AccountState {
        // Shape first, so an impossible request is never sent and no quota is spent on it. The shape rules
        // live in AccountValidation.kt, so this branch and the test that pins it are the same one.
        when (val check = checkCredentials(email, password)) {
            is CredentialCheck.Rejected -> return AccountState.Failed(check.messageFa)
            CredentialCheck.Ok -> Unit
        }
        val auth = authOrNull() ?: return AccountState.Unavailable
        return runCatching {
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).awaitResult()
            val user = result.user ?: return@runCatching AccountState.Failed(INVALID_CREDENTIALS_FA)
            // A fresh account is unverified and the pending screen it lands on says the link WAS sent —
            // so this call site must mail it, not leave the promise to the resend button. Measured on the
            // owner's handset 2026-11-06: without this line, no first mail arrived and the sentence was
            // false until «دوباره فرستادن ایمیل» was tapped
            // (docs/reports/raw/verified-email-lane-on-handset-2026-11-06.txt). The mail's own failure is
            // swallowed here on purpose: the account EXISTS and the resend button is the recovery for a
            // mail that failed, so reporting a failed registration over a sent mail would be the opposite
            // lie.
            runCatching { user.sendEmailVerification().awaitResult() }
            // A brand-new account answers with the service's own verification flag rather than an assumed
            // one: in practice a fresh account is unverified and the gate stays shut on the pending screen,
            // but the rule is the service's answer and not a constant written here.
            sessionStateFor(
                email = user.email ?: email.trim(),
                uid = user.uid,
                isVerified = user.isEmailVerified,
            )
        }.getOrElse { error -> failureState(error) }
    }

    override suspend fun signIn(email: String, password: String): AccountState {
        when (val check = checkCredentials(email, password)) {
            is CredentialCheck.Rejected -> return AccountState.Failed(check.messageFa)
            CredentialCheck.Ok -> Unit
        }
        val auth = authOrNull() ?: return AccountState.Unavailable
        return runCatching {
            val result = auth.signInWithEmailAndPassword(email.trim(), password).awaitResult()
            val user = result.user ?: return@runCatching AccountState.Failed(INVALID_CREDENTIALS_FA)
            // ONE reload, then decide off the reloaded flag: the cached one is what the token was minted
            // with, and a person who verified a moment ago would otherwise be sent back to the pending
            // screen by a stale reading.
            user.reload().awaitResult()
            val settled = auth.currentUser ?: user
            sessionStateFor(
                email = settled.email ?: email.trim(),
                uid = settled.uid,
                isVerified = settled.isEmailVerified,
            )
        }.getOrElse { error -> failureState(error) }
    }

    override suspend fun sendVerification(): AccountState {
        val auth = authOrNull() ?: return AccountState.Unavailable
        val user = auth.currentUser ?: return AccountState.Failed(NOT_SIGNED_IN_FA)
        return runCatching {
            user.sendEmailVerification().awaitResult()
            AccountState.EmailSent
        }.getOrElse { error -> failureState(error) }
    }

    override suspend fun isEmailVerified(): Boolean = runCatching {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: return@runCatching false
        user.reload().awaitResult()
        auth.currentUser?.isEmailVerified ?: false
    }.getOrDefault(false)

    override fun currentUid(): String? = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

    override fun currentEmail(): String? =
        runCatching { FirebaseAuth.getInstance().currentUser?.email }.getOrNull()

    override suspend fun verifiedSession(): VerifiedSession? = runCatching {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: return@runCatching null
        // ONE reload, then read BOTH fields off the reloaded user: two reloads is how a gate ends up
        // holding a uid from one session beside an address from another. The «together, or null» rule
        // itself is [verifiedSessionFrom], a pure function a JVM test reads.
        user.reload().awaitResult()
        val settled = auth.currentUser ?: return@runCatching null
        verifiedSessionFrom(uid = settled.uid, email = settled.email)
    }.getOrNull()

    override suspend fun sendPasswordReset(email: String): AccountState {
        // Shape only, and NOT the password floor: a reset has no password to judge. The address still
        // has to look like one, so a typo is refused before a round trip is spent on it.
        if (!isEmailShaped(email)) return AccountState.Failed(EMAIL_SHAPE_FA)
        val auth = authOrNull() ?: return AccountState.Unavailable
        return runCatching {
            auth.sendPasswordResetEmail(email.trim()).awaitResult()
            AccountState.EmailSent
        }.getOrElse { error -> resetOutcomeFor(error) }
    }

    override suspend fun signOut() {
        // Signing out of nothing is not a fault worth reporting: never throws.
        runCatching { FirebaseAuth.getInstance().signOut() }
    }

    /** The live auth handle, or null when the package carries no configuration. Never throws. */
    private fun authOrNull(): FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()

    /**
     * Turns a throwable into a state, re-throwing a cancellation first.
     *
     * A cancelled caller stays cancelled, exactly as `GoogleSignInLauncher` decides it at its own
     * `CancellationException` re-throw: a screen that walked away from this coroutine is not a fault the
     * service reported, and reporting it as one shows a Persian error nobody caused.
     */
    private fun failureState(error: Throwable): AccountState {
        if (error is CancellationException) throw error
        return AccountState.Failed(mapAuthFailureFa(error.authErrorCode(), emailTransportFaOf(error)))
    }

    /**
     * The one rule for a refused reset: mask the codes that name an address's existence, keep the rest.
     *
     * The contract asks for a reset on an unknown address to answer exactly as one on a known address. The
     * masking itself is [resetStateForCode], so a JVM test reads the very branch this call site runs
     * rather than a restatement of it.
     */
    private fun resetOutcomeFor(error: Throwable): AccountState {
        if (error is CancellationException) throw error
        return resetStateForCode(error.authErrorCode()) { emailTransportFaOf(error) }
    }

    /**
     * This lane's own framing for a transport fault, NOT the Google door's.
     *
     * `firebaseFailedFa` says «the Google identity was verified but the Firebase session was not built»,
     * which is false here: no Google identity exists on the e-mail/password lane. Measured on the owner's
     * handset on 2026-11-05, a refused e-mail sign-in showed exactly that sentence and hid the real cause.
     * The already-filtered reason is kept inside this lane's own sentence, so markup still never reaches
     * the banner.
     */
    private fun emailTransportFaOf(error: Throwable): String = emailAuthTransportFa(error.suppliedReason())
}

/**
 * The service's error code, as a plain string, or null when the throwable was not an auth failure at all.
 *
 * This is the ONE line that crosses from the SDK's typed world to the lane's pure one. Everything the code
 * then decides lives in `AccountValidation.kt`, where a JVM test can read it without a service — and where
 * the subclass trap the class comment names cannot reach it.
 */
internal fun Throwable.authErrorCode(): String? = (this as? FirebaseAuthException)?.errorCode

/** Shown when an action needs a session and none is held. */
internal const val NOT_SIGNED_IN_FA: String =
    "برای این کار باید وارد شده باشید؛ هیچ نشستی در دست نیست."
