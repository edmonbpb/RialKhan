# Account lane contract (login, register, verification gate)

Written 2026-11-05 by the controller, before any agent is dispatched. Every agent in this
lane reads THIS FILE, not a retyped prompt. If a line here is wrong, the line is fixed here
first and every later agent reads the fixed line.

## What this lane is

The owner asked for a full account path: email/password sign-in and registration, Google
sign-in, password reset, and a "waiting for e-mail verification" screen. The app today has
NO account screen (its one gate was deleted on 2026-10-17), and it DOES have a live Google
sign-in launcher (`auth/GoogleSignInLauncher.kt`). So this lane ADDS the email lane and the
two screens, and REUSES then reshapes the Google lane behind the same interface.

## File ownership (disjoint sets; one agent per set)

| Path | Owner | Notes |
| --- | --- | --- |
| `app/src/main/java/com/rialkhan/app/auth/account/AccountGateway.kt` | Wave 1 | The sealed interface, the `AccountResult` type, `verifiedSession()`. No Android, no Firebase. |
| `app/src/main/java/com/rialkhan/app/auth/account/AccountValidation.kt` | Wave 1 | Pure functions: email shape, password floor, one shared failure sentence. JVM-testable. |
| `app/src/main/java/com/rialkhan/app/auth/account/FirebaseAccountGateway.kt` | Wave 1 | THE ONLY FILE IN THIS LANE THAT MAY IMPORT FIREBASE. |
| `app/src/main/java/com/rialkhan/app/auth/account/GoogleClaimChecks.kt` | Wave 4 | Pure JWT claim reader: exp, aud, iss, nonce, non-empty email. No signature check. |
| `app/src/main/java/com/rialkhan/app/auth/account/GoogleSignInAccountSource.kt` | Wave 4 | GetGoogleIdOption + nonce; calls the existing launcher for the Firebase exchange. Sole importer of the googleid classes in this lane. |
| `app/src/main/java/com/rialkhan/app/ui/screens/account/LoginScreen.kt` | Wave 3 | Two tabs, eye toggle, remember-me, forgot, Google button. |
| `app/src/main/java/com/rialkhan/app/ui/screens/account/VerifyPendingScreen.kt` | Wave 2 | Three actions. |
| `app/src/main/java/com/rialkhan/app/ui/screens/account/AccountStrings.kt` | Wave 2 (owner) | Every Persian sentence, one per line. Waves 2 and 3 read it; never write a second copy. |
| `app/src/main/java/com/rialkhan/app/ui/account/AccountController.kt` | Wave 3 | Plain class (NOT a ViewModel): callback-based methods the screens call. |
| `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` | Wave 5 ONLY | Wires the gateway in, exposes the account state, drives the gate. No other wave touches it. |
| `app/src/main/java/com/rialkhan/app/MainActivity.kt` | Wave 5 ONLY | The gate composable sits here. |
| `app/src/test/java/com/rialkhan/app/auth/account/*` | Waves 1, 4 | Fake gateway + validation tests (W1); JWT claim tests (W4). |
| `app/src/test/java/com/rialkhan/app/ui/account/*` | Wave 3 | Controller tests with the fake gateway. |

## The interface (frozen; do not re-shape it)

```kotlin
package com.rialkhan.app.auth.account

sealed interface AccountState {
    data class SignedIn(val email: String, val uid: String) : AccountState
    data class NeedsVerification(val email: String) : AccountState
    data object EmailSent : AccountState
    data class Failed(val messageFa: String) : AccountState
    data object Unavailable : AccountState
}

interface AccountGateway {
    val isAvailable: Boolean

    suspend fun register(email: String, password: String): AccountState
    suspend fun signIn(email: String, password: String): AccountState
    suspend fun sendVerification(): AccountState
    suspend fun isEmailVerified(): Boolean
    fun currentUid(): String?
    fun currentEmail(): String?

    /** uid and email read from ONE reload, so a half session is impossible. Null when no session. */
    suspend fun verifiedSession(): VerifiedSession?

    suspend fun sendPasswordReset(email: String): AccountState
    suspend fun signOut()
}

data class VerifiedSession(val uid: String, val email: String)
```

Rules that ride on this shape:

- `Unavailable` is what EVERY method returns (or, for the getters, null/false) when the
  package carries no `google-services.json`. Nothing in this lane may throw for that reason.
- `Failed.messageFa` is a full Persian sentence supplied by the gateway. The screens never
  invent a sentence; they render what they were handed, or a string from `AccountStrings`.
- Only `FirebaseAccountGateway` imports `com.google.firebase.*`. A JVM test must be able to
  compile the whole lane without Firebase on the classpath.

## Security rules (each is a test in Wave 1)

1. Email shape and a password floor of 6 characters are checked BEFORE any call is made.
2. "user not found" and "wrong password" produce the SAME sentence, so nobody can learn which
   addresses have accounts. One constant, named once.
3. `sendPasswordReset` answers with the same success sentence for an address that has no
   account as for one that does.
4. E-mail validation is shape-only at this layer; the real answer is the service's.

## Google rules (Wave 4)

- `GetGoogleIdOption` carries a nonce = SHA-256 of a fresh UUID.
- The JWT is read ON THE DEVICE and five things are checked, each with its own Persian line:
  expiry, audience (`aud`), issuer (`iss`), nonce, and a non-empty e-mail.
- The signature is NOT verified on the device. Say so in the KDoc, in one line.
- The client id comes from `BuildConfig`. When it is blank the Google button is disabled and
  shows its reason.
- Five claim checks are pinned by JVM tests against a JWT built inside the test.

## The gate (Wave 5)

- Every path into the main shell passes the gate, not just the first. The app is one activity
  with an internal screen enum, so the gate wraps the whole `RialKhanMainApp` composable, and
  no destination inside it may render while the state needs verification.
- `AccessStateManager` currently says in its own KDoc that it gates nothing. Wave 5 reconciles
  that sentence with the new truth; it does not silently contradict it.
- A state of `NeedsVerification` shows `VerifyPendingScreen`. `Unavailable` must NOT lock a
  user out of an app that has worked without an account until now — the gate opens for it.

## Sign-out (added 2026-11-06, after the handset round found it missing)

Measured on the owner's handset on 2026-11-05: once signed in, **nothing in the UI could sign
the person out** — `AccountController.signOut()` existed but only the pending screen's
«back to sign-in» reached it. The only way to reach the sign-in screen was to delete the
Firebase session files by hand. That is the defect this section closes.

- `AccountController.signOut(onDone: () -> Unit = {})` gains a completion callback, because the
  sign-out is asynchronous and the caller must re-read the session AFTER it lands, not beside
  it. A default keeps every existing call site compiling.
- `MainViewModel.signOutOfAccount()` is the one entry point: it signs out through the controller
  and, in the callback, calls `refreshAccountState()`. The gate then reads
  `NeedsVerification("")` and shows the sign-in screen — reusing the one rule rather than
  inventing a second way to land there.
- Settings grows a sign-out control that is shown only while the ACCOUNT is signed in
  (`AccountState.SignedIn`), not while the Drive session exists. Those are two different
  questions and the card must not conflate them.


## Persian text rule (applies to every wave that writes a string)

- Write Persian only through the Write/Edit tools, then run
  `python tools/rtl_integrity.py <the file>` and require `0 finding(s)` on a NON-zero file
  count. "0 findings over 0 files" means the path was wrong, not that the text is clean.
- Also count U+064A / U+0643 / U+0629 by hand on any new Persian file: the tool has a known
  blind spot for a Persian kaf and an Arabic yeh sitting inside Persian prose.

## Test list (Wave 1, JVM, no Firebase, no device)

- register succeeds -> `SignedIn`
- register on an address already in use -> `Failed` with the shared sentence
- sign-in with a short password -> `Failed`, and NO call reaches the gateway
- sign-in with a malformed e-mail -> `Failed`, and NO call reaches the gateway
- a network error -> `Failed` carrying the gateway's own sentence
- password reset -> `EmailSent` for a known and for an unknown address, same value
- an unverified account -> `NeedsVerification`, never `SignedIn`
- `verifiedSession()` reads uid and email together, or returns null

## Build rule

- The controller runs every Gradle command. No agent runs Gradle, ever.
- The controller counts the JVM lane from `app/build/test-results/testDebugUnitTest/*.xml`,
  never from a console "BUILD SUCCESSFUL".
