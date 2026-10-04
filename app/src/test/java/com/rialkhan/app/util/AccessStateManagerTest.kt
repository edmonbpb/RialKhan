package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST_PLAN.md §3 — the gate's transition table: the two doors unlock, `lockOut()` locks, and
 * nothing about the previous entry survives it.
 *
 * Why this is plain JUnit and not Robolectric: no Robolectric test exists in this suite yet
 * (the only mention of it in `app/src/test` is a comment in `GeminiModelDiscoveryTest` saying
 * there is none), so instead of starting the first one the state was factored so the parts
 * worth pinning are pure: [AccessState] holds the transitions, and [AccessStateStore] holds the
 * three SPEC.md §3.2 keys. The map-backed store below drives the very same `read()`/`write()`
 * code the device runs through `SharedPreferences`; only the storage differs.
 */
class AccessStateManagerTest {

    /** The persisted half of the gate, kept in memory so the key names stay observable. */
    private class MapStore : AccessStateStore {
        val persisted = linkedMapOf<String, PersistedValue>()

        override fun flag(key: String, fallback: Boolean): Boolean =
            (persisted[key] as? PersistedValue.Flag)?.value ?: fallback

        override fun text(key: String): String? =
            (persisted[key] as? PersistedValue.Text)?.value

        override fun write(values: Map<String, PersistedValue>) {
            persisted.putAll(values)
        }
    }

    // ---- TEST_PLAN.md §3.1 — the guest door -----------------------------------------------

    @Test
    fun freshInstallStartsLocked() {
        val gate = AccessStateManager(MapStore())

        assertTrue("a device that never picked a door must be locked", gate.isLocked)
        assertTrue(gate.current().isLocked)
    }

    @Test
    fun guestDoorUnlocksEverythingInOneCall() {
        val store = MapStore()
        val gate = AccessStateManager(store)

        gate.enterAsGuest()

        assertFalse(gate.isLocked)
        val state = gate.current()
        assertTrue(state.isGuestMode)
        assertFalse("guest must not look like a signed-in account", state.isLoggedIn)
        assertEquals("", state.accountEmail)
        assertEquals(PersistedValue.Flag(true), store.persisted[AccessState.KEY_IS_GUEST_MODE])
        assertEquals(PersistedValue.Flag(false), store.persisted[AccessState.KEY_IS_LOGGED_IN])
    }

    // ---- the Google door -----------------------------------------------------------------

    @Test
    fun googleDoorUnlocksAsAccountAndDropsGuestMode() {
        val store = MapStore()
        val gate = AccessStateManager(store)

        gate.enterAsGuest()
        gate.signInWith("  rialkhan@example.com  ")

        assertFalse(gate.isLocked)
        val state = gate.current()
        assertTrue(state.isLoggedIn)
        assertFalse("an identity replaces the earlier guest choice", state.isGuestMode)
        assertEquals("rialkhan@example.com", state.accountEmail)
        assertEquals(PersistedValue.Text("rialkhan@example.com"), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])
    }

    // ---- TEST_PLAN.md §3.2 step 4 — locked however the user got in ----------------------

    @Test
    fun lockOutAfterGuestEntryLocksTheApp() {
        val store = MapStore()
        val gate = AccessStateManager(store)

        gate.enterAsGuest()
        gate.lockOut()

        assertTrue(gate.isLocked)
        assertTrue("the gate itself is the lock, not a hint", gate.current().isLocked)
    }

    @Test
    fun lockOutAfterGoogleSignInLocksTheApp() {
        val gate = AccessStateManager(MapStore())

        gate.signInWith("owner@example.com")
        gate.lockOut()

        assertTrue(gate.isLocked)
    }

    @Test
    fun lockOutWithoutAnyPriorEntryStaysLocked() {
        val gate = AccessStateManager(MapStore())

        gate.lockOut()

        assertTrue(gate.isLocked)
    }

    @Test
    fun lockOutAfterARelaunchStillLocksTheApp() {
        val store = MapStore()
        AccessStateManager(store).enterAsGuest()
        val relaunched = AccessStateManager(store)

        relaunched.lockOut()

        assertTrue(relaunched.isLocked)
    }

    // ---- SPEC.md §3.2 step 2 — logout clears the account, on disk too --------------------

    @Test
    fun lockOutClearsTheStoredAccountAndBothFlags() {
        val store = MapStore()
        val gate = AccessStateManager(store)
        gate.signInWith("owner@example.com")

        gate.lockOut()

        val state = gate.current()
        assertFalse(state.isLoggedIn)
        assertFalse(state.isGuestMode)
        assertEquals("", state.accountEmail)
        // SPEC.md §3.2 step 2 names this key and expects exactly this value after logout.
        assertEquals(PersistedValue.Flag(false), store.persisted[AccessState.KEY_IS_GUEST_MODE])
        assertEquals(PersistedValue.Flag(false), store.persisted[AccessState.KEY_IS_LOGGED_IN])
        assertEquals(PersistedValue.Text(""), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])
    }

    @Test
    fun lockOutIsRepeatableAndADoorStillOpensAfterwards() {
        val gate = AccessStateManager(MapStore())

        gate.enterAsGuest()
        gate.lockOut()
        gate.lockOut()
        assertTrue(gate.isLocked)

        gate.enterAsGuest()
        assertFalse(gate.isLocked)

        gate.lockOut()
        gate.signInWith("owner@example.com")
        assertFalse(gate.isLocked)
    }

    // ---- persistence round trip ----------------------------------------------------------

    @Test
    fun guestChoiceSurvivesARelaunch() {
        val store = MapStore()
        val gate = AccessStateManager(store)
        gate.enterAsGuest()

        val relaunched = AccessStateManager(store)

        assertEquals(gate.current(), relaunched.current())
        assertFalse(relaunched.isLocked)
        assertTrue(relaunched.current().isGuestMode)
    }

    @Test
    fun signedInAccountSurvivesARelaunch() {
        val store = MapStore()
        val gate = AccessStateManager(store)
        gate.signInWith("owner@example.com")

        val relaunched = AccessStateManager(store)

        assertEquals(gate.current(), relaunched.current())
        assertFalse(relaunched.isLocked)
        assertEquals("owner@example.com", relaunched.current().accountEmail)
    }

    @Test
    fun everyUpdateIsPublishedAndPersistedInOneStep() {
        val store = MapStore()
        val gate = AccessStateManager(store)

        gate.update { it.asSignedIn("owner@example.com") }

        assertEquals(gate.current(), gate.accessState.value)
        assertEquals(
            "the flow and the store must never disagree",
            gate.accessState.value,
            AccessStateManager(store).current(),
        )
    }

    /** A hand-copied state cannot keep a display address once its session is gone. */
    @Test
    fun anEmailIsNeverPersistedWithoutASession() {
        val store = MapStore()
        val gate = AccessStateManager(store)

        gate.update { AccessState(isLoggedIn = false, isGuestMode = true, accountEmail = "ghost@example.com") }

        assertEquals(PersistedValue.Text(""), store.persisted[AccessState.KEY_ACCOUNT_EMAIL])
        assertEquals("", AccessStateManager(store).current().accountEmail)
    }

    // ---- the rule itself -----------------------------------------------------------------

    /** SPEC.md §3.1 verbatim: locked means neither door is open. */
    @Test
    fun lockedIsExactlyNeitherFlagSet() {
        assertTrue(AccessState(isLoggedIn = false, isGuestMode = false).isLocked)
        assertFalse(AccessState(isLoggedIn = true, isGuestMode = false).isLocked)
        assertFalse(AccessState(isLoggedIn = false, isGuestMode = true).isLocked)
        assertFalse(AccessState(isLoggedIn = true, isGuestMode = true).isLocked)
    }

    @Test
    fun neitherDoorSetsBothFlags() {
        val reachable = listOf(
            AccessState().asGuest(),
            AccessState().asSignedIn("owner@example.com"),
            AccessState(isLoggedIn = true, isGuestMode = true, accountEmail = "x@example.com").asGuest(),
            AccessState(isLoggedIn = false, isGuestMode = true, accountEmail = "").asSignedIn("y@example.com"),
            AccessState().asLocked(),
        )

        reachable.forEach { state ->
            assertFalse("the two doors stay exclusive", state.isLoggedIn && state.isGuestMode)
        }
        assertNotEquals(AccessState().asGuest(), AccessState().asSignedIn("owner@example.com"))
    }

    @Test
    fun lockOutLeavesTheDefaultState() {
        val signedIn = AccessState(isLoggedIn = true, isGuestMode = false, accountEmail = "owner@example.com")

        assertEquals(AccessState(), signedIn.asLocked())
        assertTrue(signedIn.asLocked().isLocked)
    }

    /** SPEC.md §3.2 names these keys; a rename would silently unlock or lock the wrong thing. */
    @Test
    fun persistedKeyNamesFollowSpecSection32() {
        assertEquals("is_guest_mode", AccessState.KEY_IS_GUEST_MODE)
        assertEquals("is_logged_in", AccessState.KEY_IS_LOGGED_IN)
        assertEquals("account_email", AccessState.KEY_ACCOUNT_EMAIL)

        val store = MapStore()
        AccessStateManager(store).lockOut()

        assertTrue(store.persisted.containsKey("is_guest_mode"))
        assertTrue(store.persisted.containsKey("is_logged_in"))
        assertTrue(store.persisted.containsKey("account_email"))
    }
}
