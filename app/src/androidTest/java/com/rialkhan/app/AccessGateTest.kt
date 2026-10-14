package com.rialkhan.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-9 / PRD.md §4.5 — the lock and the two doors, witnessed on a device instead of by hand over adb.
 *
 * Every label below is copied verbatim from the production source, and each constant carries
 * either its `file:line` or the symbol it came from, so one place fixes a moved string.
 *
 * Why the state is cleared *before* the launch: the gate lives in `SharedPreferences`, and
 * `ContextImpl` caches one `SharedPreferencesImpl` per file for the life of the process. Instrumented
 * tests all share the app process, so an instance created by an earlier test would hand a fresh
 * `AccessStateManager` the previous run's in-memory values — a test that "passed" on yesterday's
 * unlocked state. `deleteSharedPreferences` drops that cached instance *and* its file, which is the
 * only reset a later `getSharedPreferences` cannot inherit.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class AccessGateTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    // ---- selectors, copied from the app -----------------------------------------------------
    private companion object {
        /** LoginScreen.kt's requestIdentity branch — the Google door. */
        const val GOOGLE_DOOR = "ورود با حساب گوگل"

        /** LoginScreen.kt's onGuestContinued card — the guest door. */
        const val GUEST_DOOR = "ورود به عنوان مهمان"

        /** LoginScreen.kt's guest-door Text — the one-tap promise printed on the guest door itself. */
        const val GUEST_PROMISE = "یک لمس کافی است: اسکن، تبدیل، تاریخچه و دستیار باز می‌شوند."

        /** LoginScreen.kt's SectionCard title — the header that says there are exactly two doors. */
        const val GATE_HEADER = "برای ادامه یکی از دو در را انتخاب کنید"

        /** AppScreen.kt:23 — the SCAN bottom-bar tab, only reachable once the gate is open. */
        const val TAB_SCAN = "اسکن فیش"

        /** AppScreen.kt:24 (the MANUAL tab) */
        const val TAB_MANUAL = "تبدیل دستی"

        /** AppScreen.kt:25 (the ASSISTANT tab) */
        const val TAB_ASSISTANT = "دستیار هوشمند"

        /** AppScreen.kt:26 (the HISTORY tab) */
        const val TAB_HISTORY = "تاریخچه"

        /** AppScreen.kt:28 (the SETTINGS tab) */
        const val TAB_SETTINGS = "تنظیمات"

        /** MainActivity.kt:132 — the top bar only exists in the unlocked Scaffold. */
        const val LOGOUT_ACTION = "خروج از حساب"

        /** AccessStateManager.kt:160 — the prefs file the gate owns. */
        const val AUTH_PREFS = "rialkhan_auth_prefs"

        /** AccessStateManager.kt:46 (the KEY_IS_LOGGED_IN flag) */
        const val KEY_IS_LOGGED_IN = "is_logged_in"

        /** AccessStateManager.kt:47 (the KEY_IS_GUEST_MODE flag) */
        const val KEY_IS_GUEST_MODE = "is_guest_mode"

        /** AccessStateManager.kt:48 — the KEY_ACCOUNT_EMAIL key: display data, but it must stay blank for a guest. */
        const val KEY_ACCOUNT_EMAIL = "account_email"

        /** Bounded, because a gate that never settles must fail the test rather than hang the suite. */
        const val TIMEOUT_MS = 10_000L

        /** The screens are long scrolls; this is how far down one is walked at most. */
        const val MAX_SWIPES = 14
    }

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var authPrefs: SharedPreferences

    @Before
    fun lockTheGateAndLaunch() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        // Commit first, then delete. The gate is written with `apply()`, whose disk write is queued
        // and can still be pending when the previous test's activity is destroyed — deleting the file
        // alone would let that late flush put yesterday's `is_guest_mode` back. A synchronous
        // `clear().commit()` on the cached instance is ordered behind any write it already queued,
        // so the delete afterwards is the last word on disk.
        // A Google session that the owner left on this phone is restored by Firebase Auth on launch
        // and rewrites the gate flags, which would make every premise below false. End it first.
        resetSignedInState()
        authPrefs = target.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
        assertTrue(
            "the gate must start from nothing, found ${authPrefs.all}",
            authPrefs.all.isEmpty(),
        )

        // Launched here rather than by `createAndroidComposeRule`, because @Before runs *inside* the
        // rule chain: an activity rule would already have drawn LoginScreen from the previous run's
        // flags before this reset could happen.
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeAndReLock() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().targetContext
            .deleteSharedPreferences(AUTH_PREFS)
    }

    @Test
    fun lockedGateOffersBothDoorsAndNothingElse() {
        rule.waitUntilExactlyOneExists(hasText(GOOGLE_DOOR), TIMEOUT_MS)
        rule.waitUntilExactlyOneExists(hasText(GUEST_DOOR), TIMEOUT_MS)

        rule.onNodeWithText(GATE_HEADER).assertIsDisplayed()
        ensureVisible(hasText(GOOGLE_DOOR))
        ensureVisible(hasText(GUEST_DOOR))
        rule.onNodeWithText(GOOGLE_DOOR).assertIsDisplayed().assertHasClickAction()
        // The hint is a child of the clickable door card, which folds it into that card's own
        // semantics node, so "the card is on screen" is the same fact as "the promise is on screen".
        rule.onNodeWithText(GUEST_PROMISE).assertIsDisplayed()

        // MainActivity.kt:120 renders LoginScreen and returns: no Scaffold, no bars, so there is no
        // destination to route around the gate. While locked, no tab label may exist at all.
        rule.onNodeWithText(TAB_SCAN).assertDoesNotExist()
        rule.onNodeWithText(TAB_MANUAL).assertDoesNotExist()
        rule.onNodeWithText(TAB_ASSISTANT).assertDoesNotExist()
        rule.onNodeWithText(TAB_HISTORY).assertDoesNotExist()
        rule.onNodeWithText(TAB_SETTINGS).assertDoesNotExist()
        rule.onNodeWithContentDescription(LOGOUT_ACTION).assertDoesNotExist()

        // An absent key is the locked state: `AccessStateManager` writes the file only when a door is
        // chosen, so reading with a `true` default would fail the test for the app doing the right
        // thing. The default here is the app's own default (`read()` uses `false`).
        assertFalse(authPrefs.getBoolean(KEY_IS_LOGGED_IN, false))
        assertFalse(authPrefs.getBoolean(KEY_IS_GUEST_MODE, false))
    }

    @Test
    fun guestDoorOpensTheTabsInOneTap() {
        rule.waitUntilExactlyOneExists(hasText(GUEST_DOOR), TIMEOUT_MS)
        ensureVisible(hasText(GUEST_DOOR))

        rule.onNodeWithText(GUEST_DOOR).performClick()

        // `hasClickAction()` is not decoration here: the manual screen prints its own «تبدیل دستی»
        // header (ManualInputScreen's own Text) and the history screen its own «تاریخچه», so without it a
        // tab label matches two nodes and the finder refuses to pick one.
        rule.waitUntilExactlyOneExists(tab(TAB_ASSISTANT), TIMEOUT_MS)
        listOf(TAB_SCAN, TAB_MANUAL, TAB_HISTORY, TAB_SETTINGS).forEach { label ->
            rule.onNode(tab(label)).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription(LOGOUT_ACTION).assertIsDisplayed()

        // The guest door writes the guest flag and no account: `AccessState.asGuest()` keeps the two
        // doors exclusive (AccessStateManager.kt:35), so being a guest is never a fake session.
        assertTrue(authPrefs.getBoolean(KEY_IS_GUEST_MODE, false))
        assertFalse(authPrefs.getBoolean(KEY_IS_LOGGED_IN, true))
        assertTrue(
            "the guest route must not store an address",
            authPrefs.getString(KEY_ACCOUNT_EMAIL, "").isNullOrBlank(),
        )
    }

    @Test
    fun googleDoorFabricatesNoSessionAndTheGuestDoorStillWorks() {
        rule.waitUntilExactlyOneExists(hasText(GOOGLE_DOOR), TIMEOUT_MS)
        ensureVisible(hasText(GOOGLE_DOOR))
        rule.onNodeWithText(GOOGLE_DOOR).assertIsDisplayed().assertIsEnabled()

        // Deliberately *not* tapped. This build really does carry a web client id for
        // `com.rialkhan.app.rkdev` (app/google-services.json), so `MainViewModel.googleSignInIntent()`
        // hands back a live picker Intent and tapping it would start an Activity outside the app under
        // test. What is checkable without leaving the process is the promise itself: the gate holds
        // no editable node any more, so no typed address can unlock it, and nothing has written a
        // session while the Google door was left standing there.
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertFalse(
            "no session may exist before a door is chosen",
            authPrefs.getBoolean(KEY_IS_LOGGED_IN, false),
        )

        ensureVisible(hasText(GUEST_DOOR))
        rule.onNodeWithText(GUEST_DOOR).performClick()
        rule.waitUntilExactlyOneExists(tab(TAB_HISTORY), TIMEOUT_MS)
        assertTrue(authPrefs.getBoolean(KEY_IS_GUEST_MODE, false))
        assertFalse(authPrefs.getBoolean(KEY_IS_LOGGED_IN, true))
    }

    /**
     * Both the gate and the manual screen are one long `verticalScroll` Column, so a node can exist
     * in semantics while sitting below the fold — and `performClick()` is hit-tested at the node's
     * real coordinates. Swipe until it is on screen, bounded so a broken layout fails the test
     * instead of spinning.
     */
    private fun ensureVisible(matcher: SemanticsMatcher) {
        if (isDisplayed(matcher)) return
        // Ask the node's own scrollable parent first; a `Column(verticalScroll)` has no scroll
        // action to answer with, so the swipe loop below is the fallback rather than dead code.
        runCatching { rule.onAllNodes(matcher)[0].performScrollTo() }
        var swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        // One swipe is a fling across a ~7000px column, so the row can sail past the top in a single
        // step; come back down the same way before declaring it unreachable.
        swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("the node never came on screen: $matcher", isDisplayed(matcher))
    }

    /** A bottom-bar destination, as only the bar itself can be clicked to. */
    private fun tab(label: String) = hasText(label, substring = false) and hasClickAction()

    /**
     * Displayed means "inside the viewport", read off the node's own bounds: `assertIsDisplayed`
     * re-runs the matcher and refuses an ambiguous one, which is exactly the case here (two keys
     * carry «۰», two buttons carry «ذخیره در تاریخچه»).
     */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val viewport = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b = node.boundsInRoot
            b.top >= 0f && b.bottom <= viewport.height && b.left >= 0f && b.right <= viewport.width
        }
    }
}
