package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Drive session's transition table, tested off-device.
 *
 * What this class used to pin was the launch gate: two doors, a `lockOut()` that closed them, and the
 * rule that a fresh install booted into a lock. The gate was deleted on 2026-10-17
 * (docs/reports/raw/no-login-gate-contract-2026-10-17.md), so those cases went with it rather than
 * being softened — see the register below.
 *
 * What is still worth pinning is the part that a wrong edit breaks silently: the session is the only
 * thing that decides whether a Drive push has an owner, it is written through one port and one commit,
 * and an address must never outlive the session it belongs to. `DriveSendBusyStateTest` and
 * `DriveAccountCardTest` pin what the card does with the answer; this pins the answer itself.
 *
 * Why this is plain JUnit and not Robolectric: no Robolectric test exists in this suite yet
 * (the only mention of it in `app/src/test` is a comment in `GeminiModelDiscoveryTest` saying
 * there is none), so instead of starting the first one the state was factored so the parts
 * worth pinning are pure: [AccessState] holds the transitions, and [AccessStateStore] holds the keys.
 * The map-backed store below drives the very same `read()`/`write()` code the device runs through
 * `SharedPreferences`; only the storage differs.
 */
class AccessStateManagerTest {

    /** The persisted half of the session, kept in memory so the key names and commits stay observable. */
    private class MapStore : AccessStateStore {
        val persisted = linkedMapOf<String, PersistedValue>()

        /** [write] calls seen, so "both keys in one commit" is a counted fact and not a hope. */
        var commits = 0
            private set

        override fun flag(key: String, fallback: Boolean): Boolean =
            (persisted[key] as? PersistedValue.Flag)?.value ?: fallback

        override fun text(key: String): String? =
            (persisted[key] as? PersistedValue.Text)?.value

        override fun write(values: Map<String, PersistedValue>) {
            commits++
            persisted.putAll(values)
        }
    }

    // ---- the two ways in ------------------------------------------------------------------

    @Test
    fun aFreshInstallHoldsNoSessionAndNoAddress() {
        val session = AccessStateManager(MapStore())

        assertFalse("a device that never signed in must not claim an owner", session.current().isLoggedIn)
        assertEquals("", session.current().accountEmail)
        assertEquals(AccessState(), session.current())
    }

    @Test
    fun signInStoresTheTrimmedAddressAndTheFlagInOneCommit() {
        val store = MapStore()
        val session = AccessStateManager(store)

        session.signInWith("  rialkhan@example.com  ")

        val state = session.current()
        assertTrue(state.isLoggedIn)
        assertEquals("rialkhan@example.com", state.accountEmail)
        assertEquals(PersistedValue.Flag(true), store.persisted[AccessState.KEY_IS_LOGGED_IN])
        assertEquals(
            PersistedValue.Text("rialkhan@example.com"),
            store.persisted[AccessState.KEY_ACCOUNT_EMAIL],
        )
        assertEquals("the flag and its address go down together or the card can show one without the other",
            1, store.commits)
    }

    /** A verified identity replaces whatever address was on record, it does not append to it. */
    @Test
    fun aNewIdentityReplacesTheAddressOnRecord() {
        val session = AccessStateManager(MapStore())
        session.signInWith("first@example.com")

        session.signInWith("second@example.com")

        assertEquals(AccessState(isLoggedIn = true, accountEmail = "second@example.com"), session.current())
    }

    @Test
    fun asSignedInCarriesNoMemoryOfTheStateBeforeIt() {
        val stale = AccessState(isLoggedIn = false, accountEmail = "ghost@example.com")

        assertEquals(AccessState(isLoggedIn = true, accountEmail = "new@example.com"), stale.asSignedIn("new@example.com"))
        assertNotEquals(AccessState().asSignedIn("owner@example.com"), AccessState())
    }

    // ---- the way out ----------------------------------------------------------------------

    @Test
    fun clearSessionEmptiesBothKeysInOneCommit() {
        val store = MapStore()
        val session = AccessStateManager(store)
        session.signInWith("owner@example.com")
        val commitsBeforeSignOut = store.commits

        session.clearSession()

        assertEquals(
            "sign-out is one commit, so a crash cannot leave an address without a session",
            commitsBeforeSignOut + 1,
            store.commits,
        )
        val state = session.current()
        assertFalse(state.isLoggedIn)
        assertEquals("", state.accountEmail)
        assertEquals(AccessState(), state)
        assertEquals(PersistedValue.Flag(false), store.persisted[AccessState.KEY_IS_LOGGED_IN])
        assertEquals(PersistedValue.Text(""), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])
    }

    @Test
    fun clearSessionWithoutAnySignInIsRepeatableAndChangesNothing() {
        val store = MapStore()
        val session = AccessStateManager(store)

        session.clearSession()
        session.clearSession()

        assertEquals(AccessState(), session.current())
        assertEquals(PersistedValue.Flag(false), store.persisted[AccessState.KEY_IS_LOGGED_IN])
        assertEquals(PersistedValue.Text(""), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])

        session.signInWith("owner@example.com")
        session.clearSession()
        assertEquals("signing out again after a sign-in must land on the same empty state",
            AccessState(), session.current())
    }

    /**
     * The sign-out window [com.rialkhan.app.ui.viewmodel.MainViewModel.signOutOfGoogle] relies on: the
     * stored record goes down synchronously while the real Google sign-out runs behind it, so the card
     * must be able to answer "no owner" before Firebase does.
     */
    @Test
    fun clearSessionTakesEffectBeforeAnyRelaunch() {
        val store = MapStore()
        val session = AccessStateManager(store)
        session.signInWith("owner@example.com")

        session.clearSession()

        assertEquals("", session.current().accountEmail)
        assertFalse(session.accessState.value.isLoggedIn)
    }

    // ---- persistence ----------------------------------------------------------------------

    @Test
    fun aSignedInSessionSurvivesARelaunch() {
        val store = MapStore()
        val session = AccessStateManager(store)
        session.signInWith("owner@example.com")

        val relaunched = AccessStateManager(store)

        assertEquals(session.current(), relaunched.current())
        assertTrue(relaunched.current().isLoggedIn)
        assertEquals("owner@example.com", relaunched.current().accountEmail)
    }

    @Test
    fun aClearedSessionSurvivesARelaunch() {
        val store = MapStore()
        AccessStateManager(store).apply {
            signInWith("owner@example.com")
            clearSession()
        }

        val relaunched = AccessStateManager(store)

        assertEquals(AccessState(), relaunched.current())
        assertFalse(relaunched.current().isLoggedIn)
    }

    @Test
    fun everyUpdateIsPublishedAndPersistedInOneStep() {
        val store = MapStore()
        val session = AccessStateManager(store)

        session.update { it.asSignedIn("owner@example.com") }

        assertEquals(session.current(), session.accessState.value)
        assertEquals(
            "the flow and the store must never disagree",
            session.accessState.value,
            AccessStateManager(store).current(),
        )
    }

    /** A hand-copied state cannot keep a display address once its session is gone. */
    @Test
    fun anEmailIsNeverPersistedWithoutASession() {
        val store = MapStore()
        val session = AccessStateManager(store)

        session.update { AccessState(isLoggedIn = false, accountEmail = "ghost@example.com") }

        assertEquals(PersistedValue.Text(""), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])
        assertEquals("", AccessStateManager(store).current().accountEmail)
    }

    /**
     * The same rule read back the other way: an address stored next to a live session is what the card
     * shows, and the flag — not the address — is what a caller must ask. A hand-edited preference can
     * buy a hand-edited label; [com.rialkhan.app.ui.viewmodel.driveAccountNameFor] answers off
     * `isLoggedIn`, which is the seam that keeps a typed-in address from becoming a Drive owner.
     */
    @Test
    fun anAddressOnRecordDoesNotMakeTheSessionSignedIn() {
        val store = MapStore()
        store.persisted[AccessState.KEY_ACCOUNT_EMAIL] = PersistedValue.Text("typed-in@example.com")

        val session = AccessStateManager(store)

        assertFalse("a stored address with no flag is not a session", session.current().isLoggedIn)
        assertEquals("typed-in@example.com", session.current().accountEmail)
    }

    // ---- the keys themselves --------------------------------------------------------------

    /**
     * The two names this store writes, pinned because they are the ones a signed-in handset already has
     * on disk (SPEC.md §3.2 still lists a third, `is_guest_mode`, which the app no longer reads).
     */
    @Test
    fun persistedKeyNamesFollowTheSessionShape() {
        assertEquals("is_logged_in", AccessState.KEY_IS_LOGGED_IN)
        assertEquals("account_email", AccessState.KEY_ACCOUNT_EMAIL)

        val store = MapStore()
        AccessStateManager(store).signInWith("owner@example.com")
        assertEquals(
            "a third key would be a new piece of state nothing cleans up - and the gate came back " +
                "through exactly such a key",
            setOf("is_logged_in", "account_email"),
            store.persisted.keys.toSet(),
        )

        val cleared = MapStore()
        AccessStateManager(cleared).clearSession()
        assertEquals(setOf("is_logged_in", "account_email"), cleared.persisted.keys.toSet())
    }

    /**
     * The install the contract measured (`docs/reports/raw/no-login-gate-contract-2026-10-17.md`, the
     * phone read): a handset whose preferences still carry `is_guest_mode = true` from before the gate
     * was deleted. That value must be scenery — never read into the session, never written back, and
     * never enough on its own to make the app say anything about an account.
     */
    @Test
    fun aGuestKeyLeftByAnOldInstallIsNeitherReadNorRewritten() {
        val store = MapStore()
        store.persisted["is_guest_mode"] = PersistedValue.Flag(true)

        val session = AccessStateManager(store)

        assertEquals("an old guest flag must not reach the session", AccessState(), session.current())

        session.signInWith("owner@example.com")
        session.clearSession()

        assertEquals(
            "the session writes its own two keys and leaves anything else in the file alone",
            setOf("is_logged_in", "account_email"),
            store.persisted.keys.toSet() - "is_guest_mode",
        )
        assertEquals(PersistedValue.Flag(true), store.persisted["is_guest_mode"])
        assertFalse(session.current().isLoggedIn)
    }
}
