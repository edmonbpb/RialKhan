package com.rialkhan.app.util

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PRD.md §4.5 — the Drive session: whether a real Google identity is held, and its address.
 * Nothing else, and it gates nothing.
 *
 * `accountEmail` is display data only (the account row in the Settings backup card). It never
 * decides anything, so a hand-edited preference buys a hand-edited label and no capability: the
 * only thing read off this state is [isLoggedIn], and the bearer token is a separate question
 * asked by the token source when a sync spends it.
 *
 * The contract changed on 2026-10-17 (docs/reports/raw/no-login-gate-contract-2026-10-17.md):
 * this used to be the launch gate — two flags plus `isLocked`, with a guest door that opened the
 * app without an account. The gate is gone, the guest door with it, and only the session the
 * Drive backup needs stayed.
 */
@Immutable
data class AccessState(
    val isLoggedIn: Boolean = false,
    val accountEmail: String = "",
) {
    /** A verified identity replaces whatever session was held before it. */
    fun asSignedIn(email: String): AccessState = AccessState(
        isLoggedIn = true,
        accountEmail = email.trim(),
    )

    companion object {
        /** Key names pinned by SPEC.md §3.2 (`is_guest_mode` was dropped with the guest door). */
        const val KEY_IS_LOGGED_IN = "is_logged_in"
        const val KEY_ACCOUNT_EMAIL = "account_email"
    }
}

/**
 * One persisted value. The session only stores what `SharedPreferences` can store, so the mapping
 * in [AccessStateManager] is the real runtime path rather than a test-only shadow of it.
 */
sealed class PersistedValue {
    data class Flag(val value: Boolean) : PersistedValue()
    data class Text(val value: String) : PersistedValue()
}

/** Persistence port for [AccessStateManager], satisfied by prefs on device and by a map in tests. */
interface AccessStateStore {
    fun flag(key: String, fallback: Boolean): Boolean

    fun text(key: String): String?

    /** One commit for the whole state, so a crash cannot leave the address ahead of the flag. */
    fun write(values: Map<String, PersistedValue>)
}

/**
 * SPEC.md §3.1 — the Drive session as reactive state, persisted exactly like
 * [ThemePreferencesManager]: read once into a `MutableStateFlow`, every change routed through
 * [update], which publishes the new value and writes it back in the same step.
 *
 * Honest by construction: the only ways in are [signInWith] and [clearSession], and
 * [signInWith] is for an address a real identity provider handed back. There is no path here
 * that accepts a typed email, which is what made the previous build claim "درایو فعال" for
 * somebody who had signed in to nothing.
 *
 * The primary constructor takes the storage port so the transitions and the key mapping can be
 * driven from a plain JVM test; the `Context` one is what the app itself calls.
 */
class AccessStateManager(
    private val store: AccessStateStore,
) {

    constructor(context: Context) : this(PreferencesAccessStateStore(context))

    private val _accessState = MutableStateFlow(read())
    val accessState: StateFlow<AccessState> = _accessState.asStateFlow()

    fun current(): AccessState = _accessState.value

    fun update(transform: (AccessState) -> AccessState) {
        val next = transform(_accessState.value)
        _accessState.value = next
        write(next)
    }

    /** Never called with user-typed text; only with the email a verified credential carried. */
    fun signInWith(accountEmail: String) = update { it.asSignedIn(accountEmail) }

    /**
     * The sign-out half, and the whole of it: both remaining keys go back to their empty values in
     * one commit, so the next launch cannot redisplay a stale account. The real Google/Firebase
     * session is a separate call — see `MainViewModel.signOutOfGoogle`.
     *
     * It navigates nothing, because there is nothing to be locked out of: the app has no gate.
     */
    fun clearSession() = update { AccessState() }

    private fun read(): AccessState = AccessState(
        isLoggedIn = store.flag(AccessState.KEY_IS_LOGGED_IN, false),
        accountEmail = store.text(AccessState.KEY_ACCOUNT_EMAIL).orEmpty(),
    )

    private fun write(state: AccessState) {
        store.write(
            mapOf(
                AccessState.KEY_IS_LOGGED_IN to PersistedValue.Flag(state.isLoggedIn),
                // An address is only ever stored next to a live session, so signing out also clears
                // it on disk and the next launch cannot redisplay a stale account.
                AccessState.KEY_ACCOUNT_EMAIL to PersistedValue.Text(
                    if (state.isLoggedIn) state.accountEmail else "",
                ),
            ),
        )
    }
}

/** The device implementation: plain private prefs, no backup rules, no network. */
private class PreferencesAccessStateStore(context: Context) : AccessStateStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun flag(key: String, fallback: Boolean): Boolean = prefs.getBoolean(key, fallback)

    override fun text(key: String): String? = prefs.getString(key, null)

    override fun write(values: Map<String, PersistedValue>) {
        val editor = prefs.edit()
        values.forEach { (key, value) ->
            when (value) {
                is PersistedValue.Flag -> editor.putBoolean(key, value.value)
                is PersistedValue.Text -> editor.putString(key, value.value)
            }
        }
        editor.apply()
    }

    private companion object {
        /** The name the session has always used, so an existing sign-in survives the update. */
        const val PREFS_NAME = "rialkhan_auth_prefs"
    }
}
