package com.rialkhan.app.auth

import android.app.Activity

/**
 * PRD.md §4.5 — the result of knocking on the Google door.
 *
 * Every case has Persian copy attached through [messageFa] so the login screen renders a real
 * reason instead of a placeholder, and so no screen can invent its own excuse.
 */
sealed class GoogleIdentityOutcome {

    /** The app cannot complete a sign-in at all: the client id and/or the library is missing. */
    object NotConfigured : GoogleIdentityOutcome()

    /** The person backed out of the system account picker. A choice, not a fault. */
    object Cancelled : GoogleIdentityOutcome()

    /**
     * An identity provider verified an address. This is the ONLY case that may flip
     * [com.rialkhan.app.util.AccessState.isLoggedIn], and it says nothing about Drive access.
     */
    data class SignedIn(val email: String) : GoogleIdentityOutcome()

    /** The attempt ran and did not succeed, with the reason to show as-is. */
    data class Failed(val reasonFa: String) : GoogleIdentityOutcome()
}

/**
 * The Persian sentence for each outcome. Kept here rather than in the screen so the wording of
 * "why this door is shut" has exactly one owner.
 */
val GoogleIdentityOutcome.messageFa: String
    get() = when (this) {
        GoogleIdentityOutcome.NotConfigured -> NOT_CONFIGURED_FA
        GoogleIdentityOutcome.Cancelled ->
            "انتخاب حساب گوگل لغو شد. هر وقت خواستید دوباره امتحان کنید، یا برای ادامه به عنوان " +
                "مهمان وارد شوید."

        is GoogleIdentityOutcome.SignedIn ->
            "هویت «$email» تأیید شد. این تأییدِ شناسایی است، نه اجازهٔ خواندن گوگل درایو؛ " +
                "توکن Drive پرسشِ جدایی است و تا همان گرفته نشود، «ارسال به Drive» دلیلش را " +
                "خودتان می‌گوید."

        is GoogleIdentityOutcome.Failed -> "ورود با گوگل کامل نشد: $reasonFa"
    }

/**
 * The Google door, as the port the login screen calls.
 *
 * One implementation exists: [GoogleSignInLauncher], which needs the web client id the
 * `com.google.gms.google-services` plugin generates from `app/google-services.json`. The interface
 * stays because the gate must behave honestly when that id is absent — it reports
 * [GoogleIdentityOutcome.NotConfigured] rather than opening a door to nowhere — and because a test
 * can hand the screen an answer without a device.
 *
 * Contract: [requestIdentity] returns a [GoogleIdentityOutcome] and never throws, and it is the
 * caller that decides whether [GoogleIdentityOutcome.SignedIn] unlocks anything.
 */
interface GoogleIdentityLauncher {

    /** False while no sign-in is possible, so the UI can say so before the first tap. */
    val isConfigured: Boolean

    /**
     * Runs the account picker. [activity] must be the hosting `Activity` (Credential Manager
     * requires one); a null host means the picker cannot launch at all.
     */
    suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome
}

private const val NOT_CONFIGURED_FA =
    "ورود با حساب گوگل روی این نصب از برنامه پیکربندی نشده است: فایل پیکربندی فایربیس " +
        "(app/google-services.json) یا شناسهٔ client وبِ ساخته‌شده از آن در دسترس نیست، پس توکن " +
        "شناسایی از گوگل خواسته نمی‌شود و هیچ نشستی ساخته نمی‌شود. تا این نباشد هیچ نشانی ایمیلی " +
        "از شما پذیرفته نمی‌شود؛ مسیر مهمان همهٔ امکانات را بی‌درنگ باز می‌کند."

