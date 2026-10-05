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
 * The Google door, as a port the UI can call today.
 *
 * It is an interface because the implementation cannot exist in this repository yet: real
 * sign-in needs an OAuth client id that only the owner can mint, plus Gradle lines the owner
 * must declare. The screen compiles and behaves honestly against either side of that.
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

/**
 * The only launcher this repository can ship honestly.
 *
 * No fake success path exists here: an address is never produced from user typing, and the
 * configured branch still cannot sign anybody in because the Credential Manager library has
 * not been declared. [UnconfiguredGoogleIdentityLauncher] reports that plainly.
 *
 * ## What the owner must add for a real «ورود با حساب گوگل»
 *
 * 1. Mint an **Android** OAuth client. Google Cloud Console → APIs & Services → Credentials →
 *    Create credentials → OAuth client ID → platform *Android*. Package name `com.rialkhan.app`
 *    plus the SHA-1 of the signing certificate — the debug one from `debug.keystore` for
 *    development and the upload certificate's for release (`keytool -list -v -keystore …`).
 *    A *Web application* client id will not work with Credential Manager.
 * 2. Hand the resulting id (it ends in `apps.googleusercontent.com`) to the app. The project
 *    already maps `.env` onto `BuildConfig`: `secrets { propertiesFileName = ".env" }` and
 *    `buildConfig = true` in `app/build.gradle.kts`. So add one line to `.env` and the matching
 *    empty placeholder to `.env.example`:
 *    `GOOGLE_ANDROID_CLIENT_ID=<the id>`
 *    and pass `BuildConfig.GOOGLE_ANDROID_CLIENT_ID` into this class. `.env` is git-ignored.
 * 3. Declare the dependencies, in the `dependencies { }` block of `app/build.gradle.kts` next to
 *    the other `implementation(libs.…)` lines. They are already catalogued in
 *    `gradle/libs.versions.toml` (`credentials = "1.5.0"`, `googleid = "1.1.1"`) and are
 *    deliberately NOT declared here:
 *    ```
 *    implementation(libs.androidx.credentials)
 *    implementation(libs.androidx.credentials.play.services)
 *    implementation(libs.googleid)
 *    ```
 * 4. Declare the Play Services version in `app/src/main/AndroidManifest.xml`, inside
 *    `<application>`, so the Credential Manager provider resolves:
 *    ```
 *    <meta-data
 *        android:name="com.google.android.gms.version"
 *        android:value="@integer/google_play_services_version" />
 *    ```
 *    `google-services.json` is still absent from this repository, so neither the Credential Manager
 *    path nor Firebase can sign anybody in yet — which is exactly what
 *    [UnconfiguredGoogleIdentityLauncher] reports, and the next section is how that changes.
 * 5. Replace the body of [requestIdentity] with the Credential Manager call, in this order:
 *    `CredentialManager.create(context)` → `BeginSignInRequest.GoogleIdTokenRequest.Builder`
 *    with `setClientId`/`setServerClientId` = the id from step 2 and
 *    `setFilterByAuthorizedAccounts(false)` → `resolveCredential`/`beginSignIn` → read the
 *    `GoogleIdTokenCredential.type == "googleid"` secret → verify that id token with
 *    `GoogleIdTokenVerifier` (never trust the raw token unverified) → return
 *    [GoogleIdentityOutcome.SignedIn] with the verified email. Dismiss the picking on
 *    `GetCredentialException`/`BeginSignInException` as [GoogleIdentityOutcome.Cancelled] only
 *    when the platform reports a cancellation.
 *
 * ## The route the owner chose for Drive: Firebase
 *
 * Steps 1–5 buy *identity* (an ID token), which unlocks the app and labels the account. It buys no
 * access token, and the backup needs an OAuth access token carrying `drive.appdata` — which
 * `AccountManager.getAuthToken("com.google", …)` will not hand a third-party app either. That refusal
 * is what [GoogleAuthManager] still reports today as `DriveAuthState.TokenUnavailable`, and it is why
 * the plain account picker on this handset cannot back anything up.
 *
 * The chosen answer is Firebase Auth (see
 * `docs/superpowers/specs/2026-10-05-google-drive-sync-design.md`), which does hand over a refreshable
 * access token for a requested scope:
 *
 * 1. Firebase console → add an Android app with package name `com.rialkhan.app` and **both** SHA-1s
 *    (the debug one from `rk-debug.keystore`, and the release certificate's, or a signed release
 *    build fails at the picker in silence).
 * 2. Authentication → Sign-in method → enable **Google**.
 * 3. Download `google-services.json` to `app/` and apply the `com.google.gms.google-services`
 *    plugin; then declare `firebase-auth` and the Play-Services auth credential entry.
 * 4. Implement `DriveTokenSource` over the Firebase user — `currentAccountName` from
 *    `firebaseAuth.currentUser?.email`, `accessToken(scope)` from
 *    `getResult(scope, /*forceRefresh*/ false).accessToken` — and pass that implementation to
 *    [CloudBackupEngine] instead of [GoogleAuthManager]. Nothing in the engine, the protocol or the
 *    seal changes: the seam exists precisely so the swap is one constructor argument.
 *
 * Identity and permission stay separate claims either way: a signed-in address has never meant
 * "Drive is on", and `push()` reports [SyncOutcome.Skipped] with the reason when no token exists.
 */
class UnconfiguredGoogleIdentityLauncher(
    private val oauthClientId: String = "",
) : GoogleIdentityLauncher {

    override val isConfigured: Boolean get() = oauthClientId.isNotBlank()

    override suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome = when {
        activity == null -> GoogleIdentityOutcome.Failed(
            "صفحهٔ میزبان در دسترس نیست؛ درخواست حساب گوگل به یک Activity نیاز دارد."
        )

        !isConfigured -> GoogleIdentityOutcome.NotConfigured

        // The id is set but the library is not, so nothing can be called. Reporting success here
        // is exactly the lie the previous build told, so this branch stays a failure.
        else -> GoogleIdentityOutcome.Failed(DEPENDENCY_MISSING_FA)
    }
}

private const val NOT_CONFIGURED_FA =
    "ورود با حساب گوگل در این نسخه از برنامه پیکربندی نشده است. برای باز شدن این در دو کار " +
        "بیرون از کد لازم است: ساختن یک «OAuth client» اندروید در Google Cloud Console، و " +
        "افزودن وابستگی‌های Credential Manager به فایل Gradle برنامه. تا پیش از این دو، هیچ " +
        "نشستی ساخته نمی‌شود و هیچ نشانی ایمیلی از شما پذیرفته نمی‌شود؛ مسیر مهمان همهٔ " +
        "امکانات را بی‌درنگ باز می‌کند."

private const val DEPENDENCY_MISSING_FA =
    "شناسهٔ client گوگل تنظیم شده است، اما کتابخانهٔ Credential Manager هنوز در فایل Gradle " +
        "برنامه اعلام نشده است؛ تا همان سه خط implementation اضافه نشوند این درخواست نمی‌تواند " +
        "اجرا شود و نشستی ساخته نمی‌شود."
