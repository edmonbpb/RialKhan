package com.rialkhan.app.auth.account

/**
 * docs/contracts/account-lane-contract.md — the account lane's shape checks and failure wording, as pure
 * functions with no Android and no Firebase in them.
 *
 * Two shapes of rule live here, and both run in a JVM test with neither on the classpath:
 *
 *  - the credential shape rules, which run BEFORE any call reaches [AccountGateway] so an impossible
 *    request is never sent (a round trip is a real cost and the quota is the owner's);
 *  - the wording rule for a refused call. "User not found" and "wrong password" resolve to the SAME
 *    sentence, [INVALID_CREDENTIALS_FA], so nobody can use this app to learn which addresses have
 *    accounts. The rule reads the service's ERROR CODE STRING rather than its exception type, and that
 *    is a measured decision, not a stylistic one:
 *
 *    * a type-based rule puts `com.google.firebase.*` on the classpath of the very test that has to
 *      check the rule, which the contract forbids;
 *    * a type-based rule is also fragile against the service's own hierarchy — measured in
 *      `firebase-auth:24.2.0`, `FirebaseAuthWeakPasswordException` is a SUBCLASS of
 *      `FirebaseAuthInvalidCredentialsException`, so a `when` that tested the parent first would
 *      swallow the weak-password answer and report the generic refusal instead.
 *
 *    The error code is a plain string the service publishes, so it crosses into a JVM test unchanged.
 */

/** How short a password may be before it is refused locally. The contract fixes this floor at 6. */
const val PASSWORD_MIN_LENGTH: Int = 6

/**
 * The one sentence for "this credential was not accepted", shared by the wrong-password answer, the
 * unknown-address answer, and an address that is already registered.
 *
 * One constant, on purpose. A second wording for any of those three cases would let a caller walk the
 * app one address at a time and learn which ones are real, which is the leak the contract forbids.
 */
internal const val INVALID_CREDENTIALS_FA: String =
    "ایمیل یا گذرواژه پذیرفته نشد."

/** Shown when the address does not look like an address. Shape only; the service is the real judge. */
internal const val EMAIL_SHAPE_FA: String =
    "شکل ایمیل درست نیست؛ یک نشانی کامل مانند name@example.com وارد کنید."

/**
 * Shown when the password is below [PASSWORD_MIN_LENGTH]. The floor is a local courtesy that saves a
 * round trip; it is not a claim about what the service will accept.
 */
internal const val PASSWORD_FLOOR_FA: String =
    "گذرواژه باید دست‌کم ۶ نویسه باشد."

/**
 * Shown when a reset mail was accepted for sending. Deliberately the same value whether the address has
 * an account or not, for the same reason the two sign-in refusals share one sentence.
 */
internal const val PASSWORD_RESET_ACCEPTED_FA: String =
    "اگر این ایمیل حسابی داشته باشد، پیوند بازنشانی گذرواژه برایش فرستاده می‌شود."

/** What a shape check decided, before any call is made. */
sealed interface CredentialCheck {

    /** Both fields passed their shape rule; the caller may now ask the gateway. */
    data object Ok : CredentialCheck

    /** A field failed its shape rule; [messageFa] is the sentence to show, and no call was made. */
    data class Rejected(val messageFa: String) : CredentialCheck
}

/**
 * The whole shape decision for a register or sign-in call, in the order the contract sets it: the
 * address first, then the password. Address-first so a malformed address is reported as malformed even
 * when the password is also short, which keeps the two rules from trading places between calls.
 */
internal fun checkCredentials(email: String, password: String): CredentialCheck = when {
    !isEmailShaped(email) -> CredentialCheck.Rejected(EMAIL_SHAPE_FA)
    !meetsPasswordFloor(password) -> CredentialCheck.Rejected(PASSWORD_FLOOR_FA)
    else -> CredentialCheck.Ok
}

/**
 * Whether an address has the shape of an address: a local part, one `@`, a dotted domain, and no
 * whitespace anywhere. Shape only — the service is the only authority on whether an address exists, and
 * this function deliberately does not pretend otherwise.
 */
internal fun isEmailShaped(email: String): Boolean = EMAIL_SHAPE.matches(email.trim())

/** Whether a password clears [PASSWORD_MIN_LENGTH]. Counted in characters, not bytes. */
internal fun meetsPasswordFloor(password: String): Boolean = password.length >= PASSWORD_MIN_LENGTH

// ================================================================
// the failure-wording rule, read off the service's error code
// ================================================================

/**
 * The error codes that must ALL resolve to [INVALID_CREDENTIALS_FA].
 *
 * `ERROR_USER_NOT_FOUND` is the leak the rule exists for: answering it differently from
 * `ERROR_WRONG_PASSWORD` would turn sign-in into an oracle for which addresses are registered.
 * `ERROR_EMAIL_ALREADY_IN_USE` joins them because the contract's own register test asks for the shared
 * sentence there too. The codes are the service's published strings, so a JVM test can pin the rule
 * without the SDK.
 */
private val SHARED_REFUSAL_CODES = setOf(
    "ERROR_USER_NOT_FOUND",
    "ERROR_WRONG_PASSWORD",
    "ERROR_INVALID_CREDENTIAL",
    "ERROR_INVALID_EMAIL",
    "ERROR_EMAIL_ALREADY_IN_USE",
)

/** The one code allowed its own sentence, because it says nothing about whether an address has an account. */
private const val WEAK_PASSWORD_CODE = "ERROR_WEAK_PASSWORD"

/**
 * The sentence a failed sign-in or register call shows, from the service's error code alone.
 *
 * [transportFallbackFa] is supplied by the caller for every code this function does not own — a blocked
 * socket, a malformed response, a rate limit — because that wording needs the transport rule living in
 * the Firebase file (`firebaseFailedFa`), which this Android-free file may not reach for. Passing it in
 * keeps this function pure and keeps «a reason the app invented is not a reason» in one place.
 *
 * The weak-password code is tested first to mirror the subclass trap the class comment names, even though
 * it is not a member of the shared set and the two orders would agree here.
 */
internal fun mapAuthFailureFa(errorCode: String?, transportFallbackFa: String): String = when {
    errorCode == WEAK_PASSWORD_CODE -> PASSWORD_FLOOR_FA
    errorCode in SHARED_REFUSAL_CODES -> INVALID_CREDENTIALS_FA
    else -> transportFallbackFa
}

/**
 * Whether a failed call carried a code the shared refusal owns.
 *
 * Exposed separately so the password-reset rule can ask the same question sign-in asks: these are the
 * codes that must be masked into an acceptance, because they are the ones that name an address's
 * existence.
 */
internal fun isSharedRefusalCode(errorCode: String?): Boolean = errorCode in SHARED_REFUSAL_CODES

/**
 * The fallback sentence for a transport or configuration failure on the EMAIL/password lane.
 *
 * `firebaseFailedFa` (`auth/GoogleSignInLauncher.kt`) is written for the GOOGLE door: its own words are
 * «the Google identity was verified but the Firebase session was not built», which is false on this lane,
 * where no Google identity was involved at all. Measured on the owner's handset on 2026-11-05: a refused
 * e-mail sign-in showed that sentence verbatim, blaming a Google step that never ran, and the real cause
 * — the e-mail provider being switched off in the console — was buried inside it.
 *
 * So this lane names its own framing and keeps the transport's own reason inside it, the same way the
 * Google lane does: [transportReason] is the already-filtered reason (`Throwable.suppliedReason()`), so a
 * page of markup still never becomes banner prose.
 */
internal fun emailAuthTransportFa(transportReason: String): String =
    "درخواست انجام نشد: $transportReason"

// ================================================================
// the Google door's failure wording, told apart by the picker's own TYPE
// ================================================================

/**
 * The two Credential Manager failure types this lane must tell apart, as the plain strings the library
 * publishes — read with `javap` from the cached `credentials:1.5.0` artifact, not from memory, so a JVM
 * test can pin the rule without that library on the classpath.
 *
 * `android.credentials.GetCredentialException.TYPE_NO_CREDENTIAL` is the one that matters, and why it
 * matters is a measurement rather than a guess. On the owner's handset (2026-11-05) a tap on the Google
 * button produced, in `logcat`:
 *
 *     CredentialManager: Remote provider response timed out for:
 *       com.google.android.gms/.../credman.service.GoogleIdService
 *     CredentialManager: Get credential errorMsg=Cancelled by signal.
 *
 * and the app showed the person «No credentials available», which reads as «you have no account». The
 * device held two Google accounts at that moment. The framework folds a provider that never answered
 * into the same `TYPE_NO_CREDENTIAL` as a genuine miss, so the type alone cannot prove which happened —
 * which is exactly why the app may not translate it into «no account» and must say what it knows: the
 * service returned nothing, and it may simply not have answered. Naming that difference is this rule's
 * whole job; the library's own text is kept beside it as the witness a support conversation needs.
 */
internal const val CRED_NO_CREDENTIAL_TYPE = "android.credentials.GetCredentialException.TYPE_NO_CREDENTIAL"

/** The request was interrupted before it could be answered — transient, so the answer is «try again». */
internal const val CRED_INTERRUPTED_TYPE = "android.credentials.GetCredentialException.TYPE_INTERRUPTED"

/** What a returned-nothing picker says: NOT «you have no account», which the device disproved. */
internal const val GOOGLE_DOOR_NO_ANSWER_FA =
    "سرویسِ گوگلِ این دستگاه هیچ گزینه‌ای برای انتخاب برنگرداند؛ این با «حساب نداشتن» یکی نیست، " +
        "پس یک‌بار دیگر تلاش کن و اگر تکرار شد، اتصالِ گوگل را بررسی کن."

/** A request that was cut short: nothing about the account is known, so the only honest advice is retry. */
internal const val GOOGLE_DOOR_INTERRUPTED_FA =
    "درخواستِ ورودِ گوگل نیمه‌کاره ماند؛ یک‌بار دیگر تلاش کن."

/** A failure this rule does not own and that carried no readable text at all. */
internal const val GOOGLE_DOOR_UNKNOWN_FA = "ورودِ گوگل با خطایی تمام شد که خوانده نشد."

/**
 * The sentence a refused Google picker shows, from the failure TYPE alone.
 *
 * The person-visible half is this lane's; the library's own reason ([rawReason]) is kept beside it in
 * parentheses as a Latin witness, the way `GeminiClient` and `userVisibleSignInFailureFa` already set a
 * system fact apart from a Persian clause. A type this rule does not own keeps its own reason rather
 * than being dressed in a sentence about accounts, because an invented reason is not a reason.
 */
internal fun googleDoorFailureFa(type: String?, rawReason: String?): String {
    val witness = rawReason?.takeIf { it.isNotBlank() }
    val sentenceFa = when (type) {
        CRED_NO_CREDENTIAL_TYPE -> GOOGLE_DOOR_NO_ANSWER_FA
        CRED_INTERRUPTED_TYPE -> GOOGLE_DOOR_INTERRUPTED_FA
        else -> null
    }
    return when {
        sentenceFa != null && witness != null -> "$sentenceFa ($witness)"
        sentenceFa != null -> sentenceFa
        witness != null -> witness
        else -> GOOGLE_DOOR_UNKNOWN_FA
    }
}

/**
 * What a refused password reset answers, from the service's error code.
 *
 * This is the reset half of the one rule, and it is pure so a JVM test executes the very branch
 * `FirebaseAccountGateway.resetOutcomeFor` runs. The masking is driven by [isSharedRefusalCode] — the SAME
 * set sign-in reads — so the two callers cannot disagree about which codes are the telling ones:
 *
 *  - a code that names an address's existence is masked into [AccountState.EmailSent], because reading it
 *    as a failure would turn this screen into an oracle for which addresses are registered;
 *  - anything else is a failure carrying the transport's own sentence, because a blocked socket says
 *    nothing about whether the address has an account and calling it a success would be the silent
 *    «everything worked» the honesty rule forbids.
 *
 * The fallback is a lambda so the transport wording stays in the Firebase file and this function stays
 * pure: it is only invoked on the branch that needs it, so the Android-free file never has to reach for
 * `firebaseFailedFa`.
 */
internal fun resetStateForCode(errorCode: String?, transportFallbackFa: () -> String): AccountState =
    if (isSharedRefusalCode(errorCode)) AccountState.EmailSent
    else AccountState.Failed(transportFallbackFa())

// ================================================================
// the session rules, pure so a JVM test reads the branches the gateway runs
// ================================================================

/**
 * The state a session's own answer describes, and the single rule behind "verified" versus "pending".
 *
 * Both `FirebaseAccountGateway.register` and `FirebaseAccountGateway.signIn` end here, so the difference
 * between the two entry points cannot drift into "one path is willing to call an unverified account signed
 * in". The contract's two cases are this function's two branches: a verified answer is
 * [AccountState.SignedIn], and anything else is [AccountState.NeedsVerification], never signed in on the
 * strength of a flag nobody read.
 */
internal fun sessionStateFor(email: String, uid: String, isVerified: Boolean): AccountState {
    val address = email.trim()
    return if (isVerified) AccountState.SignedIn(email = address, uid = uid)
    else AccountState.NeedsVerification(address)
}

/**
 * A uid and an address read together, or null.
 *
 * The contract's rule is "together, or null", and a half session is the shape it exists to forbid: a uid
 * with no address, or an address with no uid, cannot name an account and must never be offered as one.
 * Blank is absent, for both fields. `FirebaseAccountGateway.verifiedSession` reads both fields from ONE
 * reload and hands them here, so the reload count and the pairing rule are decided in two places that
 * cannot disagree about what a whole session is.
 */
internal fun verifiedSessionFrom(uid: String?, email: String?): VerifiedSession? {
    val settledUid = uid?.takeIf { it.isNotBlank() } ?: return null
    val settledEmail = email?.takeIf { it.isNotBlank() } ?: return null
    return VerifiedSession(uid = settledUid, email = settledEmail)
}

/**
 * The shape of an address, built from a class rather than pasted literal metacharacters: one or more
 * non-`@` non-space characters, a single `@`, a domain label, and at least one dotted suffix. It refuses
 * `a@b`, `a@@b` and anything with a space, and it accepts nothing else it was not written for — which is
 * the honest limit of a shape check.
 */
private val EMAIL_SHAPE = Regex("^[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+$")
