package com.rialkhan.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-9 / PRD.md §4.5, repointed 2026-10-17 — the promise the app makes now that the lock is gone.
 *
 * This class used to witness a gate: a screen with exactly two doors, nothing reachable until one was
 * chosen. That screen, its guest door and the flag that opened it were deleted by
 * docs/reports/raw/no-login-gate-contract-2026-10-17.md, so the premise here is the replacement that
 * contract states as "done": the shell opens with no account on record, every bottom-bar destination
 * draws its own body, and the only thing a missing session blocks is the pair of Drive rows — which
 * must be blocked *visibly*, as a disabled control next to a banner naming the sign-in button in the
 * same card (contract decisions 1, 2, 3 and 5).
 *
 * **How a returned gate turns this red.** Not by luck: (1) while a whole-screen lock is drawn there is
 * no `Scaffold`, so no bar and no tab node exists — `MainActivity.kt:99-113` is where the bar is built
 * today, unconditionally — and every wait below would time out; (2) the three labels the retired door
 * carried are asserted absent from the launch screen *and* from each of the five destinations this class
 * walks, and they appear in no `app/src/main` source at all right now, so the check is a real absence
 * guard rather than a copy of live UI. The per-destination half was measured on 2026-10-17: a door line
 * planted inside the Settings card left this class green while only the launch screen was checked, so
 * that half is what makes the sentence true rather than the part that was assumed; (3) `خروج از حساب`
 * exists in production at exactly one place, the sign-out
 * row of the Settings card (`SettingsScreen.kt:970`), which is composed only while a session is held
 * (`SettingsScreen.kt:912`, `GoogleSignInControl`), so asserting it absent here also fails if the
 * top-bar logout icon the gate era carried is ever restored.
 *
 * **Every literal is copied from the production source, never typed.** The Persian strings were sliced
 * out of the lines each one cites below by a script that read the file rather than retyping it
 * (hand-typed escapes corrupt RTL text on this host), and the two constants the banner and the button
 * share are compared in Kotlin — see `theSignInRowIsOfferedAndTheSignOutRowIsNot`.
 *
 * **Why the session is ended before the launch.** "No account" is this class's premise, so it is set
 * rather than hoped for: `resetSignedInState()` (AppStateReset.kt:18) signs Firebase out and drops
 * `rialkhan_auth_prefs`, and `AccessStateManager` reads that file when the activity's own view model is
 * constructed, i.e. after the reset, because the launch happens here and not in the rule chain.
 * Consequence the controller should know: running this class leaves the handset signed out of Drive, so
 * `auth/DriveSendResultTest` now reads the stored state instead of assuming yesterday's session.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class AccessGateTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    // ---- selectors, copied from the app -----------------------------------------------------
    private companion object {
        /** AppScreen.kt:22 — the `SCAN` entry's `titleFa`, the bottom-bar destination. */
        const val TAB_SCAN = "اسکن فیش"

        /** AppScreen.kt:23 (the `MANUAL` entry's `titleFa`) */
        const val TAB_MANUAL = "تبدیل دستی"

        /** AppScreen.kt:24 (the `ASSISTANT` entry's `titleFa`) */
        const val TAB_ASSISTANT = "دستیار هوشمند"

        /** AppScreen.kt:25 (the `HISTORY` entry's `titleFa`) */
        const val TAB_HISTORY = "تاریخچه"

        /** AppScreen.kt:27 (the `SETTINGS` entry's `titleFa`) */
        const val TAB_SETTINGS = "تنظیمات"

        /** MainActivity.kt:235 — the app bar's own `text`; proof the Scaffold is drawn, not a lock. */
        const val WORD_MARK = "ریال‌خوان"

        // One body landmark per destination: the tab label says the bar was clicked, this says a screen
        // was drawn. A gate that let the bar through but blanked the body would pass one and fail here.
        /** ScanScreen.kt:316 — the `text` under the viewfinder frame. */
        const val LANDMARK_SCAN = "رسید را در کادر قرار دهید یا از گالری انتخاب کنید"

        /** ManualInputScreen.kt:233 — the `text` of the manual converter's own hint. */
        const val LANDMARK_MANUAL = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید"

        /** AssistantScreen.kt:284 — the assistant header's `text`. */
        const val LANDMARK_ASSISTANT = "دستیار مالی هوشمند"

        /** HistoryScreen.kt:177 — the `text` of the history search field. */
        const val LANDMARK_HISTORY = "جستجو در مبلغ، حروف و یادداشت…"

        /** SettingsScreen.kt:93 — `SettingsTabs[0]`, the first inner tab the Settings screen draws. */
        const val LANDMARK_SETTINGS = "ظاهر"

        /** SettingsScreen.kt:93 — `SettingsTabs[3]`, the inner tab that carries the backup cards. */
        const val TAB_BACKUP = "پشتیبان‌گیری"

        /** SettingsScreen.kt:738 — the `title` of the «Drive and Google account» card. */
        const val DRIVE_CARD = "حساب گوگل و Drive"

        /** SettingsScreen.kt:714 — the `title` of the local-backup card, which needs no account. */
        const val SECTION_LOCAL = "پشتیبان‌گیری محلی"

        /** SettingsScreen.kt:722 — the first local `BackupButton` `label`, written by `exportBackupLocally`. */
        const val LOCAL_WRITE = "ساخت فایل پشتیبان"

        /** SettingsScreen.kt:723 — the second local `BackupButton` `label`, read by `restoreBackupLocally`. */
        const val LOCAL_RESTORE = "بازیابی از آخرین فایل"

        /** SettingsScreen.kt:785 — the `label` of the Drive push row. */
        const val DRIVE_SEND = "ارسال به Drive"

        /** SettingsScreen.kt:790 — the `label` of the Drive pull row. */
        const val DRIVE_RESTORE = "بازیابی از Drive"

        /** SettingsScreen.kt:961 — the `text` of the sign-in `Button` inside `GoogleSignInControl`. */
        const val GOOGLE_SIGN_IN = "ورود با حساب گوگل"

        /** SettingsScreen.kt:1019 — the head clause of `DriveNoSessionFa`, the banner for no session. */
        const val NO_SESSION_HEAD = "هنوز با هیچ حساب گوگلی وارد نشده‌اید"

        /**
         * SettingsScreen.kt:1019 — the guillemet-quoted button name inside `DriveNoSessionFa`: the same
         * two characters the sentence uses to point at `GoogleSignInControl`'s own `text`.
         */
        const val NO_SESSION_NAMES_THE_BUTTON = "«ورود با حساب گوگل»"

        /** SettingsScreen.kt:970 — the sign-out row's `label`, composed only while a session is held. */
        const val SIGN_OUT = "خروج از حساب"

        // The door copy this contract retired. Kept as needles: production has none of these strings
        // today, so finding one on screen means a gate came back.
        const val RETIRED_GUEST_DOOR = "ورود به عنوان مهمان"
        const val RETIRED_GATE_HEADER = "برای ادامه یکی از دو در را انتخاب کنید"
        const val RETIRED_GUEST_PROMISE = "یک لمس کافی است: اسکن، تبدیل، تاریخچه و دستیار باز می‌شوند."

        /** AccessStateManager.kt:36 — `KEY_IS_LOGGED_IN`, the one flag the session record carries. */
        const val KEY_IS_LOGGED_IN = "is_logged_in"

        /** AccessStateManager.kt:37 — `KEY_ACCOUNT_EMAIL`, the address that flag belongs to. */
        const val KEY_ACCOUNT_EMAIL = "account_email"

        /** AccessStateManager.kt:144 — the prefs file the Drive session lives in. */
        const val AUTH_PREFS = "rialkhan_auth_prefs"

        /** Bounded, because a shell that never draws must fail the test rather than hang the suite. */
        const val TIMEOUT_MS = 10_000L
        const val LAUNCH_TIMEOUT_MS = 20_000L

        /** The Settings screen is a long scroll; this is how far one is walked at most. */
        const val MAX_SWIPES = 14
    }

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var authPrefs: SharedPreferences

    @Before
    fun holdNoAccountAndLaunch() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        // Commit first, then delete. `AccessStateManager` writes with `apply()`, whose disk write is
        // queued, so deleting the file alone can let a late flush put yesterday's session back; a
        // synchronous `clear().commit()` on the cached instance is ordered behind any write it already
        // queued. `deleteSharedPreferences` then drops the `ContextImpl` instance the next
        // `getSharedPreferences` would otherwise hand this run — the process is shared across the whole
        // instrumented pass, so without this the state read back below is another class's leftover.
        resetSignedInState()
        authPrefs = target.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
        // The premise, read rather than assumed: no flag, no address. `AccessStateManager`'s own `read`
        // uses `false` for the flag and an empty address, so an absent key means exactly that state.
        assertTrue(
            "this run must start with no account on record, found ${authPrefs.all}",
            authPrefs.all.isEmpty(),
        )

        // Launched here rather than by `createAndroidComposeRule`, because @Before runs *inside* the rule
        // chain and an activity rule would draw the app from the previous run's session before the reset.
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeAndLeaveNoSession() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().targetContext
            .deleteSharedPreferences(AUTH_PREFS)
    }

    /**
     * Contract "done" 1, 2 and 5: the app opens inside the shell with no account, every destination
     * reachable from the bar draws its own body, and no lock is drawn anywhere on the way.
     */
    @Test
    fun theShellOpensWithNoAccountAndEveryTabDrawsItsOwnBody() {
        rule.waitUntilExactlyOneExists(hasText(WORD_MARK), LAUNCH_TIMEOUT_MS)

        // The five `inBottomBar` entries of `AppScreen` — `AppScreen.bottomBarEntries` filters the sixth
        // out, so this is the whole of the bar. `hasClickAction()` is not decoration: `LANDMARK_HISTORY`
        // and the history header carry the same words as this tab's label, so a bare text match would be
        // refused as ambiguous.
        val tabs = listOf(
            TAB_SCAN to LANDMARK_SCAN,
            TAB_MANUAL to LANDMARK_MANUAL,
            TAB_ASSISTANT to LANDMARK_ASSISTANT,
            TAB_HISTORY to LANDMARK_HISTORY,
            TAB_SETTINGS to LANDMARK_SETTINGS,
        )
        tabs.forEach { (label, _) ->
            rule.waitUntilExactlyOneExists(tab(label), LAUNCH_TIMEOUT_MS)
        }

        // No lock, said in the words the lock itself used: none of the three retired door strings may be
        // on the screen the app opens on — nor on any of the five destinations walked below. The second
        // half is not decoration. Measured on the handset 2026-10-17: planting the guest-door line inside
        // the Settings backup card left this class green, because the launch-screen check runs before any
        // tab is clicked and never composes that screen. A guard that names a string has to look at every
        // screen the shell can draw, or it only covers the one place a returned gate would never hide.
        assertNoRetiredDoorCopy()

        tabs.forEach { (label, landmark) ->
            ensureVisible(tab(label), "the «$label» tab")
            rule.onAllNodes(tab(label))[0].performClick()
            // The body, not just the bar: `MainActivity.kt:129-142` crosses over to the destination and
            // its `when` has no branch that draws nothing, so an empty body fails here as loudly as a
            // missing tab would.
            rule.waitUntilAtLeastOneExists(hasText(landmark, substring = true), TIMEOUT_MS)
            assertNoRetiredDoorCopy()
        }
    }

    /**
     * Contract "done" 3 and 5, the blocked half: with no session the two Drive rows are shut, the local
     * rows are not, and the shut pair says where the missing session is bought — in the same card.
     */
    @Test
    fun onlyTheDriveRowsAreBlockedAndTheCardSaysWhichButtonFixesThem() {
        openBackupCard()

        // Both rows exist and are still on screen: a row that vanished would leave nothing to explain.
        val send = nodesCarrying(DRIVE_SEND)
        val restore = nodesCarrying(DRIVE_RESTORE)
        assertEquals("«$DRIVE_SEND» must be one node", 1, send.size)
        assertEquals("«$DRIVE_RESTORE» must be one node", 1, restore.size)
        assertTrue(
            "with no session on record «$DRIVE_SEND» must not be pressable: ${disabledReport(send)}",
            isDisabled(send[0]),
        )
        assertTrue(
            "with no session on record «$DRIVE_RESTORE» must not be pressable: ${disabledReport(restore)}",
            isDisabled(restore[0]),
        )

        // The rest of the same backup tab is not shut: the local pair needs no account, and the contract
        // keeps it working ("Backup to Google Drive still works" is the only thing that waits).
        val local = nodesCarrying(LOCAL_WRITE) + nodesCarrying(LOCAL_RESTORE)
        assertEquals("the two local backup rows must both be one node each", 2, local.size)
        local.forEach { node ->
            assertTrue("the local row needs no session and must stay pressable: ${disabledReport(listOf(node))}",
                !isDisabled(node))
        }

        // The reason, next to the shut control: `driveAccountLabelFa(null)` answers `DriveNoSessionFa`
        // (SettingsScreen.kt:1004), the banner that names the button, and it sits above the shut rows in
        // the same card (SettingsScreen.kt:773-788).
        ensureVisible(hasText(NO_SESSION_HEAD, substring = true), "the no-session banner")
        val banners = nodesCarryingSubstring(NO_SESSION_HEAD)
        assertTrue("the Drive card shows no no-session banner: $NO_SESSION_HEAD", banners.isNotEmpty())
        val quoting = nodesCarryingSubstring(NO_SESSION_NAMES_THE_BUTTON)
        assertTrue(
            "the banner does not name the sign-in control in its own sentence: $NO_SESSION_NAMES_THE_BUTTON",
            quoting.isNotEmpty(),
        )

        // The order is read from `positionInRoot`, not from `boundsInRoot`. Measured on the handset
        // 2026-10-17: the banner sat at y=2145 with a size of 758x197 and the button at y=2410 with
        // 900x135, while `boundsInRoot` answered `Rect(0,0,0,0)` for both — that property is the clipped
        // box, so a node below the fold of its scroll container reports an empty rect. Comparing on it
        // would have been comparing two zeros, which is why this line carries the laid-out positions.
        val bannerTop = quoting[0].positionInRoot.y
        val buttonTop = nodesCarrying(GOOGLE_SIGN_IN)[0].positionInRoot.y
        assertTrue(
            "the banner that points at «$GOOGLE_SIGN_IN» must sit above it in this card, so the sentence " +
                "is read before the control it names: banner=$bannerTop button=$buttonTop",
            bannerTop < buttonTop,
        )
    }

    /**
     * Contract "done" 4: a sign-in control is offered where the backup needs it, and it is a real
     * Google request rather than a typed address. The sign-out row is absent here for the same reason it
     * is present once a session is held — both are branches of one `if` in `GoogleSignInControl`.
     */
    @Test
    fun theSignInRowIsOfferedAndTheSignOutRowIsNot() {
        openBackupCard()

        ensureVisible(hasText(GOOGLE_SIGN_IN, substring = false), "the sign-in button")
        val offered = nodesCarrying(GOOGLE_SIGN_IN)
        assertEquals("«$GOOGLE_SIGN_IN» must be exactly one node", 1, offered.size)
        // The button is offered pressable: it answers a not-configured build on its own rather than
        // being hidden until the launcher says it can work (`GoogleSignInControl`, SettingsScreen.kt:919).
        rule.onNode(hasText(GOOGLE_SIGN_IN, substring = false)).assertIsEnabled()
        assertTrue(
            "the sign-in row must carry a click action or it is a caption, not a control",
            offered[0].config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick),
        )

        assertNoNodeCarries(SIGN_OUT)

        // The sentence and the control it quotes are checked against each other, in Kotlin, with no
        // device in the way: if either literal is re-worded on its own, the banner stops naming the
        // button and this line is what says so.
        assertTrue(
            "the banner quotes a different label than the button carries: banner quotes " +
                "«$NO_SESSION_NAMES_THE_BUTTON» but the button's own text is «$GOOGLE_SIGN_IN»",
            NO_SESSION_NAMES_THE_BUTTON.contains(GOOGLE_SIGN_IN),
        )
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** Settings tab, then the backup inner tab, then the Drive card itself. */
    private fun openBackupCard() {
        rule.waitUntilExactlyOneExists(tab(TAB_SETTINGS), LAUNCH_TIMEOUT_MS)
        ensureVisible(tab(TAB_SETTINGS), "the «$TAB_SETTINGS» tab")
        rule.onAllNodes(tab(TAB_SETTINGS))[0].performClick()

        rule.waitUntilExactlyOneExists(tab(TAB_BACKUP), TIMEOUT_MS)
        ensureVisible(tab(TAB_BACKUP), "the «$TAB_BACKUP» inner tab")
        rule.onAllNodes(tab(TAB_BACKUP))[0].performClick()

        rule.waitUntilExactlyOneExists(hasText(DRIVE_CARD, substring = true), TIMEOUT_MS)
        rule.waitUntilExactlyOneExists(hasText(SECTION_LOCAL, substring = true), TIMEOUT_MS)

        // The card that draws the sign-in control is also the card a returned gate would have to name,
        // so the absence check runs here as well. Measured on the handset 2026-10-17: the five-destination
        // sweep in the first test stops at each tab's *first* inner state and never composes this card,
        // so a door line planted in it stayed green until this call existed.
        assertNoRetiredDoorCopy()
    }

    /** A bottom-bar or inner-tab destination, as only the bar itself can be clicked to. */
    private fun tab(label: String) = hasText(label, substring = false) and hasClickAction()

    /** Every node whose `Text` list contains this exact string, merged tree. */
    private fun nodesCarrying(label: String): List<SemanticsNode> =
        rule.onAllNodes(hasText(label, substring = false)).fetchSemanticsNodes()

    /** Every node that carries this string anywhere inside its `Text`, merged tree. */
    private fun nodesCarryingSubstring(needle: String): List<SemanticsNode> =
        rule.onAllNodes(hasText(needle, substring = true)).fetchSemanticsNodes()

    /** A shut control carries `Disabled` in its own semantics; read, never inferred from a grey colour. */
    private fun isDisabled(node: SemanticsNode): Boolean = node.config.contains(SemanticsProperties.Disabled)

    /** What the disabled reading was made of, so a failure says which node it looked at. */
    private fun disabledReport(nodes: List<SemanticsNode>): String =
        "disabled=${nodes.count(::isDisabled)} of ${nodes.size}, " +
            "click-action=${nodes.count { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }}"

    /** The three strings the deleted gate owned, asserted absent from whatever screen is up right now. */
    private fun assertNoRetiredDoorCopy() {
        assertNoNodeCarries(RETIRED_GUEST_DOOR)
        assertNoNodeCarries(RETIRED_GATE_HEADER)
        assertNoNodeCarries(RETIRED_GUEST_PROMISE)
    }

    /** Nothing on screen carries this text — the shape of "that screen is gone", not "it is hidden". */
    private fun assertNoNodeCarries(needle: String) {
        val hits = nodesCarryingSubstring(needle)
        if (hits.isNotEmpty()) {
            fail("«$needle» belongs to the deleted sign-in gate, yet ${hits.size} node(s) carry it now")
        }
    }

    /**
     * The Settings column is one long `verticalScroll`, so a node can exist in semantics while sitting
     * below the fold — and `performClick()` is hit-tested at the node's real coordinates. Swipe until it
     * is on screen, bounded so a broken layout fails the test instead of spinning.
     */
    private fun ensureVisible(matcher: SemanticsMatcher, what: String) {
        if (isDisplayed(matcher)) return
        // Ask the node's own scrollable parent first; a `Column(verticalScroll)` has no scroll action to
        // answer with, so the swipe loop below is the fallback rather than dead code.
        runCatching { rule.onAllNodes(matcher)[0].performScrollTo() }
        var swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        // One swipe is a fling across a long column, so the row can sail past the top in a single step;
        // come back down the same way before declaring it unreachable.
        swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("$what never came on screen: $matcher", isDisplayed(matcher))
    }

    /**
     * Displayed means "inside the viewport", read off the node's own bounds: `assertIsDisplayed` re-runs
     * the matcher and refuses an ambiguous one, which is exactly the case here — two nodes carry
     * «تنظیمات» and two more carry the backup tab's own label.
     */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val viewport = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b = node.boundsInRoot
            // The empty-rect guard is load-bearing, measured on the handset 2026-10-17: `boundsInRoot` is
            // the clipped box, so a row below the fold of its scroll container answers `Rect(0,0,0,0)` —
            // and zero passes every comparison below, which made this check say "on screen" for a node it
            // had not looked at and turned `ensureVisible` into a no-op that never scrolled once.
            b.width > 0f && b.height > 0f &&
                b.top >= 0f && b.bottom <= viewport.height &&
                b.left >= 0f && b.right <= viewport.width
        }
    }
}
