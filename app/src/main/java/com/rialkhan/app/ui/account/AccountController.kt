package com.rialkhan.app.ui.account

import android.app.Activity
import android.content.Context
import com.rialkhan.app.auth.GoogleIdentityLauncher
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.account.AccountGateway
import com.rialkhan.app.auth.account.AccountState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * docs/contracts/account-lane-contract.md — the account screen's brain, as a plain class the two
 * screens call rather than a `ViewModel`.
 *
 * It is NOT a ViewModel on purpose. Every other screen in this app reads its state off
 * `MainViewModel`, which Wave 5 owns; this lane's screens were written before that wiring existed and
 * the contract keeps the two apart so a Wave 3 change can never move a Wave 5 file. A controller is a
 * plain object with callback-based methods, so a JVM test can drive it with a fake [AccountGateway] and
 * a fake [GoogleIdentityLauncher] and no device, no Firebase, and no Compose runtime.
 *
 * What it owns, and what it deliberately does not:
 *
 *  - it CALLS the lane ([AccountGateway] and the Google door) and hands the answer to the caller's
 *    callback, so a screen never holds a coroutine or a service;
 *  - it does NOT decide any wording, with one exception: the half-session guard on the check-status
 *    action below. Every other sentence a person reads arrives inside [AccountState], inside
 *    [GoogleIdentityOutcome], or from `ui/screens/account/AccountStrings`; the single constant in this
 *    file exists because the gateway has no state that names «verified flag with no address», so the
 *    guard that refuses to sign in on it names that one sentence right next to itself;
 *  - it does NOT run the shape checks. Those live in `AccountValidation` and are run by the gateway
 *    before a call is made, so writing them a second time here would be the copy that drifts away from
 *    the rule a real service obeys.
 *
 * The one piece of state it does hold is the remember-me address. It is display data only, exactly
 * like `AccessState.accountEmail`: a remembered address prefills the field and unlocks nothing. A
 * password is never stored, on any path, because a screen that could re-send a stored password is the
 * one thing this contract's security rules exist to forbid.
 *
 * [scope] is the HOST's coroutine scope — Wave 5 passes the one it already owns for this screen — so a
 * callback arrives on the main thread in the app, and a test passes `Dispatchers.Unconfined` to make each
 * launched body run to completion before the call returns. The controller never launches on a scope it
 * does not own, and it never outlives the host that built it.
 */
class AccountController(
    private val gateway: AccountGateway,
    private val googleLauncher: GoogleIdentityLauncher?,
    private val rememberedEmailStore: RememberedEmailStore,
    private val scope: CoroutineScope,
) {

    /**
     * False while no account can be created or signed into, so the screen can say so before a tap
     * rather than making the person tap a button that cannot answer.
     */
    val isAvailable: Boolean get() = gateway.isAvailable

    /** Whether the Google door can be opened at all; the button is shown disabled with its reason. */
    val isGoogleConfigured: Boolean get() = googleLauncher?.isConfigured == true

    /**
     * The address the person asked to be remembered, or null when none was. Read during composition to
     * prefill the sign-in field; it is display data and it authorises nothing.
     */
    fun rememberedEmail(): String? = rememberedEmailStore.read()

    /**
     * The sign-in tab's submit. [remember] is the tick beside the field, and it means two different
     * things on the two outcomes: UNTICKED always forgets whatever was remembered before, because that
     * is what the person asked for; TICKED records the address only once the sign-in actually succeeded,
     * so a refusal never leaves a promise behind that a typed address is a working credential.
     *
     * A password is never stored on any path — `RememberedEmailStore` has no field that could hold one.
     *
     * The answer goes to [onResult] unchanged. A [AccountState.SignedIn] there means the gate may open;
     * everything else is a sentence for the screen to render.
     */
    fun signIn(email: String, password: String, remember: Boolean, onResult: (AccountState) -> Unit) {
        launchSafely {
            val state = gateway.signIn(email, password)
            when {
                !remember -> rememberedEmailStore.clear()
                state is AccountState.SignedIn -> rememberedEmailStore.write(email.trim())
            }
            onResult(state)
        }
    }

    /** The register tab's submit. The answer is the gateway's, untouched, exactly as [signIn] handles it. */
    fun register(email: String, password: String, onResult: (AccountState) -> Unit) {
        launchSafely {
            onResult(gateway.register(email, password))
        }
    }

    /**
     * The forgot-password link. The gateway answers the same value for a known and for an unknown
     * address, and nothing here adds a branch that could tell them apart.
     */
    fun sendPasswordReset(email: String, onResult: (AccountState) -> Unit) {
        launchSafely {
            onResult(gateway.sendPasswordReset(email))
        }
    }

    /**
     * The pending screen's «send a fresh link». The answer is the gateway's, untouched — a success or a
     * refusal is a sentence for the screen to render, exactly as on the other forwarding calls.
     */
    fun sendVerification(onResult: (AccountState) -> Unit) {
        launchSafely {
            onResult(gateway.sendVerification())
        }
    }

    /**
     * The pending screen's «check status»: ask the service again whether the address has been verified.
     *
     * This is the honest half of the pair, and it is the ONE place the three session questions are
     * asked together, in this order:
     *
     *  1. is there a session at all — a uid AND an address, read together
     *     ([AccountGateway.verifiedSession])? Two fields off one reload is the only shape that cannot
     *     hand back a half session.
     *  2. if there is one, has its address actually been verified ([AccountGateway.isEmailVerified])?
     *     The session read alone does NOT answer this, and that gap is the defect this method exists to
     *     close: a person who registered and never opened the mail link holds a perfectly good session,
     *     so a check that stopped at step 1 (or that read only uid+address) would call them signed in and
     *     open the shell on an unverified account. `register` and `signIn` already refuse that; the gate
     *     must not be the one door that lets it through.
     *  3. with no session at all, the answer is [AccountState.NeedsVerification] with a BLANK address,
     *     which the gate reads as «show the sign-in screen»: the frozen state set has no «signed out»
     *     member, and a blank address is how this lane already spells «no account is named». The gate's
     *     rule is total and documented where it is read, so this is a chosen contract rather than an
     *     accident of an empty string.
     *
     * A verified flag whose address or uid is blank is still refused with [INCOMPLETE_SESSION_FA]
     * rather than a [AccountState.SignedIn] holding an empty field. An unusable build answers
     * [AccountState.Unavailable] before any call is made.
     */
    fun checkVerification(onResult: (AccountState) -> Unit) {
        if (!gateway.isAvailable) {
            onResult(AccountState.Unavailable)
            return
        }
        launchSafely {
            val session = gateway.verifiedSession()
            val verified = gateway.isEmailVerified()
            onResult(
                when {
                    // The verified flag is read for every path, so an unverified session can never be
                    // signed in — the gap between "a session exists" and "the address is verified".
                    session != null && verified ->
                        AccountState.SignedIn(email = session.email, uid = session.uid)
                    session != null -> AccountState.NeedsVerification(session.email)
                    verified -> {
                        val email = gateway.currentEmail()
                        val uid = gateway.currentUid()
                        if (!email.isNullOrBlank() && !uid.isNullOrBlank()) {
                            AccountState.SignedIn(email = email, uid = uid)
                        } else {
                            AccountState.Failed(INCOMPLETE_SESSION_FA)
                        }
                    }
                    // No session, not verified: a blank address the gate reads as «sign in».
                    else -> AccountState.NeedsVerification(gateway.currentEmail() ?: "")
                },
            )
        }
    }

    /**
     * The way out of the account — the pending screen's «back to sign-in» and the Settings card's own
     * sign-out both come through here: it drops the session so the gate stops holding a state that
     * needs verification, then reports through [onDone].
     *
     * The callback is the reason this method cannot be a plain call: the gateway's sign-out is
     * ASYNCHRONOUS — it lands on [scope] after this call has already returned — so a caller that must
     * act on the signed-out session has to re-read the session AFTER the drop, never beside it, or the
     * caller races the drop and can publish the old state back. The default keeps every existing call
     * site compiling unchanged: the pending screen's «back to sign-in» has nothing to do after the
     * drop and passes no callback.
     */
    fun signOut(onDone: () -> Unit = {}) {
        launchSafely {
            gateway.signOut()
            onDone()
        }
    }

    /**
     * The Google door, run by whichever launcher the app injected.
     *
     * A null launcher, or one whose `isConfigured` is false, answers [GoogleIdentityOutcome.NotConfigured]
     * BEFORE the picker is touched — the same honesty `GoogleSignInControl` keeps in Settings: a person
     * learns why the door is shut up front instead of after a dead tap. The outcome the launcher does
     * produce is passed through untouched; only [GoogleIdentityOutcome.SignedIn] names an address, and it
     * is the caller that decides whether that opens the shell.
     */
    fun signInWithGoogle(host: Activity?, onResult: (GoogleIdentityOutcome) -> Unit) {
        val launcher = googleLauncher
        if (launcher == null || !launcher.isConfigured) {
            onResult(GoogleIdentityOutcome.NotConfigured)
            return
        }
        launchSafely {
            onResult(launcher.requestIdentity(host))
        }
    }

    /**
     * Launches [block] on the caller's scope and swallows nothing silently: the lane's contract is that
     * no gateway method throws, so this is a belt rather than a rule — but a coroutine launched from a
     * click must not take the process down with it, so a failure becomes a dropped answer rather than a
     * crash. The gateway already answers a refusal with a sentence, which is the path that actually runs.
     */
    private fun launchSafely(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    private companion object {

        /**
         * The one sentence this file owns: shown when the service says the address is verified but the
         * session it would sign in with is missing its address or its uid. A verified flag with no
         * address is a half session, and turning that into a [AccountState.SignedIn] with a blank field
         * is exactly what the lane contract forbids — so the person is asked to sign in again instead.
         */
        const val INCOMPLETE_SESSION_FA = "اطلاعات حساب شما ناقص است؛ دوباره وارد شوید."
    }
}

/**
 * The remember-me address, as storage. Kept behind a port so the controller test runs on a JVM with no
 * `Context`, and so the one thing this store may hold — an address, never a password — is stated where
 * the store is declared rather than promised in a comment three files away.
 */
interface RememberedEmailStore {

    /** The remembered address, or null when none is held. */
    fun read(): String?

    /** Remembers one address, replacing any held before it. */
    fun write(email: String)

    /** Forgets the remembered address. */
    fun clear()
}

/**
 * The device implementation: one private preference, one key, and nothing else.
 *
 * It lives in its own prefs file rather than the Drive session's (`rialkhan_auth_prefs`): the Drive
 * session answers «is a Google identity held», and mixing a typed-and-remembered address into that file
 * would put a user-typed string one key away from the flag that decides whether a session exists. One
 * file, one meaning.
 */
class PrefsRememberedEmailStore(context: Context) : RememberedEmailStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY_REMEMBERED_EMAIL, null)
        ?.takeIf { it.isNotBlank() }

    override fun write(email: String) {
        prefs.edit().putString(KEY_REMEMBERED_EMAIL, email).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY_REMEMBERED_EMAIL).apply()
    }

    private companion object {
        const val PREFS_NAME = "rialkhan_account_prefs"
        const val KEY_REMEMBERED_EMAIL = "remembered_email"
    }
}
