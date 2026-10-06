package com.rialkhan.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Put the app back behind its own gate.
 *
 * Clearing `rialkhan_auth_prefs` is not enough on a phone whose owner really signed in: Firebase
 * keeps its session in `com.google.firebase.auth.api.Store.*` / `...crypto.*`, and Play Services
 * keeps the picker's account in `com.google.android.gms.signin.xml`. The app restores from those on
 * the next launch and rewrites the gate flags, so a test that only deletes its own prefs would find
 * a logged-in app and blame the app for a session it left behind.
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
