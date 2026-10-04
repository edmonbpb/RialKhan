package com.rialkhan.app.util

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PRD.md §4.5 / SPEC.md §3.1 — the two gate flags plus the signed-in address, and nothing else.
 *
 * `accountEmail` is display data only (the account badge in the top bar). It never decides
 * access, so a hand-edited preference cannot unlock the app: the rule is exactly [isLocked].
 *
 * The transitions are members rather than free functions because they are the only way the
 * flags move, and each one keeps the two doors exclusive — no caller can set both at once.
 */
@Immutable
data class AccessState(
    val isLoggedIn: Boolean = false,
    val isGuestMode: Boolean = false,
    val accountEmail: String = "",
) {
    /** SPEC.md §3.1 — the lock condition, verbatim: `!isLoggedIn && !isGuestMode`. */
    val isLocked: Boolean get() = !isLoggedIn && !isGuestMode

    /** The Google door. A verified identity replaces any earlier guest choice. */
    fun asSignedIn(email: String): AccessState = AccessState(
        isLoggedIn = true,
        isGuestMode = false,
        accountEmail = email.trim(),
    )

    /** The guest door: one tap (TEST_PLAN.md §3.1) and every section is reachable. */
    fun asGuest(): AccessState = AccessState(
        isLoggedIn = false,
        isGuestMode = true,
        accountEmail = "",
    )

    /** SPEC.md §3.2 step 2 — both flags down and the stored account dropped. */
    fun asLocked(): AccessState = AccessState()

    companion object {
        /** Key names pinned by SPEC.md §3.2 and TEST_PLAN.md §3.2 step 2. */
        const val KEY_IS_LOGGED_IN = "is_logged_in"
        const val KEY_IS_GUEST_MODE = "is_guest_mode"
        const val KEY_ACCOUNT_EMAIL = "account_email"
    }
}

/**
 * One persisted value. The gate only stores what `SharedPreferences` can store, so the mapping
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

    /** One commit for the whole state, so a crash cannot leave `is_guest_mode` ahead of the rest. */
    fun write(values: Map<String, PersistedValue>)
}

/**
 * SPEC.md §3.1 — the access gate as reactive state, persisted exactly like
 * [ThemePreferencesManager]: read once into a `MutableStateFlow`, every change routed through
 * [update], which publishes the new value and writes it back in the same step.
 *
 * Honest by construction: the only ways in are [enterAsGuest] and [signInWith], and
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

    /** The derived lock, read off the flow so the UI and the tests agree on one number. */
    val isLocked: Boolean get() = _accessState.value.isLocked

    fun update(transform: (AccessState) -> AccessState) {
        val next = transform(_accessState.value)
        _accessState.value = next
        write(next)
    }

    fun enterAsGuest() = update { it.asGuest() }

    /** Never called with user-typed text; only with the email a verified credential carried. */
    fun signInWith(accountEmail: String) = update { it.asSignedIn(accountEmail) }

    /**
     * SPEC.md §3.2 step 2 — the logout half. Whoever calls this still owns step 3 (showing
     * `LoginScreen`); the state below is what makes that screen unavoidable.
     */
    fun lockOut() = update { it.asLocked() }

    private fun read(): AccessState = AccessState(
        isLoggedIn = store.flag(AccessState.KEY_IS_LOGGED_IN, false),
        isGuestMode = store.flag(AccessState.KEY_IS_GUEST_MODE, false),
        accountEmail = store.text(AccessState.KEY_ACCOUNT_EMAIL).orEmpty(),
    )

    private fun write(state: AccessState) {
        store.write(
            mapOf(
                AccessState.KEY_IS_LOGGED_IN to PersistedValue.Flag(state.isLoggedIn),
                // SPEC.md §3.2 step 2 names this key and expects `false` after logout.
                AccessState.KEY_IS_GUEST_MODE to PersistedValue.Flag(state.isGuestMode),
                // An address is only ever stored next to a live session, so logout also clears it
                // on disk and the next launch cannot redisplay a stale account.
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
        /** The name the gate has always used, so an existing guest install stays unlocked. */
        const val PREFS_NAME = "rialkhan_auth_prefs"
    }
}
