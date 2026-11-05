package com.rialkhan.app.auth.account

/**
 * docs/contracts/account-lane-contract.md — the account lane, as a shape with no Android and no
 * Firebase in it.
 *
 * This file is the frozen seam the whole lane reads. Nothing here imports `android.*` or
 * `com.google.firebase.*`, so the entire lane compiles on a JVM with neither on the classpath, and a
 * JVM test can hand a screen or a controller an answer without a device. [FirebaseAccountGateway] is
 * the only implementation that talks to Firebase; every other caller reads these five states.
 *
 * The shape is fixed by the contract ("frozen; do not re-shape it"), because the screens of Waves 2
 * and 3 were written against these exact names before either screen existed. A rename here is a
 * silent change to a file another wave owns.
 */
sealed interface AccountState {

    /**
     * A session exists and its address is verified. This is the state a real account opens the shell on.
     *
     * It is not the ONLY one: [Unavailable] also opens the shell, because a build with no account
     * service at all must not lock anyone out of an app that worked without an account before this
     * lane existed. The gate's own KDoc names both, and that pairing is deliberate rather than a hole.
     */
    data class SignedIn(val email: String, val uid: String) : AccountState

    /** A session exists but the address is not verified yet: the gate shows the pending screen. */
    data class NeedsVerification(val email: String) : AccountState

    /** A reset mail was accepted for sending. Identical for a known and for an unknown address. */
    data object EmailSent : AccountState

    /** The attempt ran and did not succeed, with the sentence to show. Always a full Persian sentence. */
    data class Failed(val messageFa: String) : AccountState

    /** No `google-services.json` in the package: every method answers this rather than throwing. */
    data object Unavailable : AccountState
}

/**
 * The account lane, as the port the screens and the controller call.
 *
 * One implementation exists: [FirebaseAccountGateway]. The interface stays because a JVM test has to
 * be able to answer for it without Firebase on the classpath, and because the gate must behave
 * honestly when the package carries no `google-services.json` — every call then answers
 * [AccountState.Unavailable] (or, for the getters, null/false) rather than throwing.
 *
 * Contract, and every method below keeps it: nothing here throws. The shape checks of
 * `AccountValidation` run BEFORE a call is made, and the answer for an unusable credential never
 * says which half was wrong.
 */
interface AccountGateway {

    /** False while no account can be created or signed into, so the screen can say so before a tap. */
    val isAvailable: Boolean

    suspend fun register(email: String, password: String): AccountState

    suspend fun signIn(email: String, password: String): AccountState

    suspend fun sendVerification(): AccountState

    suspend fun isEmailVerified(): Boolean

    fun currentUid(): String?

    fun currentEmail(): String?

    /**
     * uid and email read from ONE reload, so a half session is impossible. Null when no session.
     *
     * Reading the two fields off two separate reloads is exactly how a gate ends up holding a uid
     * from one session and an address from the next; the single reload is the reason this method
     * exists beside the two getters.
     */
    suspend fun verifiedSession(): VerifiedSession?

    suspend fun sendPasswordReset(email: String): AccountState

    suspend fun signOut()
}

/** A uid and the address it belongs to, read together. */
data class VerifiedSession(val uid: String, val email: String)
