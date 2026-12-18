package com.rialkhan.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Leave the app holding no Google session at all.
 *
 * The gate this used to reinstall itself behind was removed on 2026-10-17
 * (docs/reports/raw/no-login-gate-contract-2026-10-17.md); what is left to reset is the one account
 * fact the app still keeps, and that fact decides whether the Drive rows in Settings can move.
 *
 * Clearing `rialkhan_auth_prefs` is not enough on a phone whose owner really signed in: Firebase
 * keeps its session in `com.google.firebase.auth.api.Store.*` / `...crypto.*`, and Play Services
 * keeps the picker's account in `com.google.android.gms.signin.xml`. The app restores from those on
 * the next launch and rewrites its own record, so a test that only deleted its own prefs would find
 * a signed-in app and blame the app for a session it left behind.
 *
 * Deleting the files is the part a test may do on its own; the in-memory `FirebaseAuth` instance is
 * signed out too, so nothing re-flushes them while the activity starts.
 */
internal fun resetSignedInState() {
    val target = InstrumentationRegistry.getInstrumentation().targetContext
    runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() }
    File(target.applicationInfo.dataDir, "shared_prefs")
        .listFiles()
        ?.filter { it.name.startsWith("com.google.firebase.auth") || it.name.startsWith("com.google.android.gms.signin") }
        ?.forEach { runCatching { it.delete() } }
    target.getSharedPreferences("rialkhan_auth_prefs", android.content.Context.MODE_PRIVATE)
        .edit().clear().commit()
    target.deleteSharedPreferences("rialkhan_auth_prefs")
}

/**
 * Skip the one-time app-lock suggestion dialog.
 *
 * On a fresh install `MainActivity` shows that `AlertDialog` on first launch (app lock off, suggestion
 * never shown, a biometric method available). It is a modal window over the shell and a second Compose
 * root, so a UI test that starts from empty app data sees two roots and `onRoot()` refuses the
 * ambiguous matcher. Writing the flag the dialog itself writes on dismissal is the state a returning
 * user has; no session, database or other preference is touched.
 */
internal fun markAppLockSuggestionShown() {
    val target = InstrumentationRegistry.getInstrumentation().targetContext
    target.getSharedPreferences("rialkhan_preferences", android.content.Context.MODE_PRIVATE)
        .edit()
        .putBoolean(com.rialkhan.app.util.ThemePreferencesManager.KEY_APP_LOCK_SUGGESTION, true)
        .commit()
}
