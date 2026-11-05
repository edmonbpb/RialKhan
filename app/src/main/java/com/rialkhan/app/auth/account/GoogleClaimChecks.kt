package com.rialkhan.app.auth.account

import com.google.gson.JsonParser
import com.rialkhan.app.auth.Rfc4648Base64
import java.security.MessageDigest
import java.util.UUID

/**
 * docs/contracts/account-lane-contract.md — the Google id token, read off the device as five claims with
 * no Android and no Firebase in this file.
 *
 * The signature is NOT verified on the device: this file asserts nothing about who signed the token, and
 * it cannot — a JVM test and a phone both have no Google public key here, and pretending otherwise would
 * be the one claim in the lane nobody could check. What it does assert is what the contract asks for and
 * what a device can honestly read: that the token has not expired, that it was minted for THIS app
 * (`aud`), that it came from Google (`iss`), that it answers the very request this app made (`nonce`), and
 * that it names an address at all. The signature question belongs to the service that already validates
 * the credential, which is why the exchange step is a separate call and not a line in this file.
 *
 * Every refusal carries its own Persian sentence, one per check, because the five failures are five
 * different things a person or a support conversation may need to tell apart — a clock that disagrees with
 * the network, a client id that no longer matches the package, a token minted for another app, a
 * response that answered somebody else's request, and a token that names nobody.
 */

/** What reading and judging a Google id token decided. Mirrors [CredentialCheck]'s Ok/Rejected shape. */
internal sealed interface GoogleClaimCheck {

    /** Every claim held; the token may now be exchanged for a session. */
    data object Ok : GoogleClaimCheck

    /** A claim failed; [messageFa] is the sentence to show. */
    data class Rejected(val messageFa: String) : GoogleClaimCheck
}

/** The five things this reader takes off a Google id token. Every field is optional: a token may lack any. */
internal data class GoogleTokenClaims(
    val expirySeconds: Long?,
    val audience: List<String>,
    val issuer: String?,
    val nonce: String?,
    val email: String?,
)

/**
 * The claims inside an id token, or null when the token is not readable as one.
 *
 * The token is three dot-separated base64url segments; only the middle one is the claim set. A token whose
 * shape is not that, whose middle segment is not base64url, or whose middle segment is not JSON answers
 * null rather than throwing — a malformed token is a refusal, not a crash. Nothing is verified here; this
 * is the read, and [judgeGoogleClaims] is the decision.
 */
internal fun readGoogleTokenClaims(idToken: String?): GoogleTokenClaims? {
    val segment = idToken?.split('.')?.getOrNull(1) ?: return null
    val json = base64UrlDecode(segment)?.toString(Charsets.UTF_8) ?: return null
    return runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        GoogleTokenClaims(
            expirySeconds = root.get("exp")?.takeIf { it.isJsonPrimitive }?.asLong,
            // `aud` is a string for a single audience and an array for several; the spec allows both, and
            // Google sends a plain string, so both shapes are read rather than only the one seen so far.
            audience = root.get("aud")?.let { field ->
                when {
                    field.isJsonArray -> field.asJsonArray.mapNotNull { it.takeIf { c -> c.isJsonPrimitive }?.asString }
                    field.isJsonPrimitive -> listOf(field.asString)
                    else -> emptyList()
                }
            }.orEmpty(),
            issuer = root.get("iss")?.takeIf { it.isJsonPrimitive }?.asString,
            nonce = root.get("nonce")?.takeIf { it.isJsonPrimitive }?.asString,
            email = root.get("email")?.takeIf { it.isJsonPrimitive }?.asString,
        )
    }.getOrNull()
}

/**
 * The five checks the contract names, in the order it names them: expiry, audience, issuer, nonce, and a
 * non-empty address. The first failure is the answer; a later claim is never reached once an earlier one
 * has failed, so the sentence shown is about the earliest thing that was wrong rather than a race between
 * five readings.
 *
 * The audience and the nonce are supplied by the caller because they are this app's own values — the web
 * client id it was configured with, and the half-space-free string it minted for this one request — and
 * neither may be defaulted here: an expected value invented in this file would make the check pass against
 * tokens it was never meant for.
 */
internal fun judgeGoogleClaims(
    claims: GoogleTokenClaims,
    expectedNonce: String,
    expectedAudience: String,
    nowSeconds: Long,
): GoogleClaimCheck {
    val expiry = claims.expirySeconds
    val nonce = claims.nonce
    val email = claims.email
    val issuer = claims.issuer
    return when {
        expiry == null || expiry <= nowSeconds ->
            GoogleClaimCheck.Rejected(TOKEN_EXPIRED_FA)

        expectedAudience !in claims.audience ->
            GoogleClaimCheck.Rejected(TOKEN_WRONG_AUDIENCE_FA)

        issuer == null || issuer !in GOOGLE_ISSUERS ->
            GoogleClaimCheck.Rejected(TOKEN_WRONG_ISSUER_FA)

        nonce.isNullOrBlank() || nonce != expectedNonce ->
            GoogleClaimCheck.Rejected(TOKEN_NONCE_MISMATCH_FA)

        email.isNullOrBlank() ->
            GoogleClaimCheck.Rejected(TOKEN_NO_EMAIL_FA)

        else -> GoogleClaimCheck.Ok
    }
}

/**
 * The whole judgement for one id token, in one call: read the claims, then run the five checks. A token
 * that cannot be read at all is [TOKEN_UNREADABLE_FA] rather than a crash, so a caller in a composable
 * never has to know which of the six refusals it holds.
 */
internal fun judgeGoogleToken(
    idToken: String?,
    expectedNonce: String,
    expectedAudience: String,
    nowSeconds: Long,
): GoogleClaimCheck {
    val claims = readGoogleTokenClaims(idToken) ?: return GoogleClaimCheck.Rejected(TOKEN_UNREADABLE_FA)
    return judgeGoogleClaims(claims, expectedNonce, expectedAudience, nowSeconds)
}

/**
 * The nonce the picker carries, from a fresh UUID: SHA-256 of the UUID's own bytes, hex, 64 characters.
 *
 * The contract fixes the shape ("SHA-256 of a fresh UUID"). Hashed rather than carried raw because the
 * value rides out to Google in the request and comes back inside the token, and a digest of a one-off UUID
 * is both a value nobody can predict from a previous sign-in and a value that reveals nothing when it is
 * read back. [uuid] is a parameter so a JVM test can pin the exact mapping without a device.
 */
internal fun googleNonceFrom(uuid: String): String =
    MessageDigest.getInstance("SHA-256").digest(uuid.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }

/** A nonce for one request, from a fresh random UUID. The only impure thing in this file. */
internal fun freshGoogleNonce(): String = googleNonceFrom(UUID.randomUUID().toString())

/**
 * base64url as JWT writes it, unwrapped to the standard alphabet and re-padded, then handed to the one
 * codec this repo already owns (`Rfc4648Base64`, `auth/CloudDataKey.kt`). Reused rather than re-written so
 * there is one decoder to trust: a second one here would be a second place for a strictness bug to hide.
 */
private fun base64UrlDecode(segment: String): ByteArray? {
    val normalized = segment.replace('-', '+').replace('_', '/')
    val padded = when (normalized.length % 4) {
        0 -> normalized
        2 -> "$normalized=="
        3 -> "$normalized="
        else -> return null
    }
    return Rfc4648Base64.decode(padded)
}

/** Google signs under two spellings of its own issuer; both are Google and a token must carry one. */
private val GOOGLE_ISSUERS = setOf("https://accounts.google.com", "accounts.google.com")

/** The token's own clock ran out before this reading. */
internal const val TOKEN_EXPIRED_FA =
    "زمانِ اعتبار این توکنِ گوگل گذشته است؛ دوباره وارد شو تا توکنِ تازه گرفته شود."

/** The token was minted for another client id, so this install is not its audience. */
internal const val TOKEN_WRONG_AUDIENCE_FA =
    "این توکن برای این برنامه صادر نشده است؛ شناسهٔ مخاطبِ آن با شناسهٔ این نصب نمی‌خواند."

/** The token did not come from Google at all. */
internal const val TOKEN_WRONG_ISSUER_FA =
    "صادرکنندهٔ این توکن گوگل نیست؛ توکنی که از گوگل نیامده باشد پذیرفته نمی‌شود."

/** The token answers a different request than the one this app made. */
internal const val TOKEN_NONCE_MISMATCH_FA =
    "امضای یک‌بارمصرفِ این توکن با درخواستِ خودمان نمی‌خواند؛ پاسخ به درخواستِ دیگری داده شده است."

/** The token carries no address, so it names no account to open. */
internal const val TOKEN_NO_EMAIL_FA =
    "توکنِ گوگل هیچ نشانی ایمیلی نداشت؛ بدون نشانی، حسابی ساخته نمی‌شود."

/** A token that could not be read as a JWT at all: three segments, a base64url claim set, JSON inside. */
internal const val TOKEN_UNREADABLE_FA =
    "توکنِ گوگل خوانده نشد؛ ساختار سه‌بخشیِ آن درست نبود و هیچ ادعایی از آن بیرون نیامد."
