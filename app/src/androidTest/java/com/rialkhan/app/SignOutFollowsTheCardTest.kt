package com.rialkhan.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The other half of the contract `AccessGateTest` measures: what the Settings backup card does once a
 * session it is holding is let go.
 *
 * `AccessGateTest` proves the card *refuses* correctly while no account is on record. Nothing on the
 * handset proved the reverse transition — that pressing the sign-out row ends the stored session and
 * that the card re-derives itself from the new state instead of keeping the address it was built with.
 * That gap is not hypothetical: the card reads a plain getter (`MainViewModel.driveAccountName`) over
 * the stored session, and nothing else the screen observes moves when someone signs out, so a card that
 * merely *read* that getter kept printing the address of a session that had just been let go, with both
 * Drive rows still enabled beside it. `BackupTab` collects `MainViewModel.accessState` for exactly that
 * reason (`SettingsScreen.kt`), and this class is the witness that the correction is load-bearing.
 *
 * **How a returned defect turns this red.** The four claims are separate and each has its own line: the
 * banner stops naming the recorded address and becomes the no-session sentence; the sign-out row is
 * replaced by the sign-in button; the two Drive rows go from pressable to shut; and the stored record
 * itself comes back empty through the same prefs API the app reads at launch. Restoring the card to
 * `remember { }` — i.e. remembering the address instead of deriving it from the collected state — leaves
 * the first three red while the fourth stays green, which is what attributes a failure to the screen
 * rather than to the sign-out call. Making `AccessStateManager.clearSession` publish without persisting
 * leaves only the fourth red, which is the reverse attribution.
 *
 * **Why this class needs a signed-in handset and `AccessGateTest` needs the opposite.** The row under
 * test is drawn only while the card holds an address, and that address is the *live* session's
 * (`driveAccountNameFor` asks the stored record first and then `FirebaseAuth.currentUser`), so writing
 * the flag into prefs by hand is not enough to produce it — the address has to come from a real sign-in.
 * So the premise here is the owner's own session, read from prefs before the launch and asserted rather
 * than assumed, and this class deliberately does not reset anything at the start. The consequence the
 * controller knows: running it signs the handset out of Drive (that is the measurement), so a sign-in is
 * needed afterwards before any Drive-send measurement can run again.
 *
 * **Every Persian literal is spliced from the declarations `AccessGateTest.kt` already carries, never
 * typed.** Hand-typed RTL escapes corrupt on this host, so the bytes come off disk (see the note in that
 * file). The two classes therefore pin the same strings twice; a re-worded label has to move in both,
 * and this is the price of the test classes staying self-contained.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class SignOutFollowsTheCardTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    // ---- selectors, copied from the app -----------------------------------------------------
    private companion object {
        /** AppScreen.kt — the `titleFa` of the Settings entry in the bottom bar. */
        const val TAB_SETTINGS = "تنظیمات"

        /** SettingsScreen.kt — the inner Settings tab that carries the backup cards. */
        const val TAB_BACKUP = "پشتیبان‌گیری"

        /** SettingsScreen.kt — the `title` of the Drive and Google account card. */
        const val DRIVE_CARD = "حساب گوگل و Drive"

        /** SettingsScreen.kt — the `title` of the local-backup card, the one that needs no account. */
        const val SECTION_LOCAL = "پشتیبان‌گیری محلی"

        /** SettingsScreen.kt — the first local `BackupButton` label. */
        const val LOCAL_WRITE = "ساخت فایل پشتیبان"

        /** SettingsScreen.kt — the second local `BackupButton` label. */
        const val LOCAL_RESTORE = "بازیابی از آخرین فایل"

        /** SettingsScreen.kt — the `label` of the Drive push row. */
        const val DRIVE_SEND = "ارسال به Drive"

        /** SettingsScreen.kt — the `label` of the Drive pull row. */
        const val DRIVE_RESTORE = "بازیابی از Drive"

        /** SettingsScreen.kt — the sign-in `Button`'s `text` inside `GoogleSignInControl`. */
        const val GOOGLE_SIGN_IN = "ورود با حساب گوگل"

        /** SettingsScreen.kt — the head clause of the no-session sentence the banner falls back to. */
        const val NO_SESSION_HEAD = "هنوز با هیچ حساب گوگلی وارد نشده‌اید"

        /** SettingsScreen.kt — the sign-out row's `label`, drawn only while a session is held. */
        const val SIGN_OUT = "خروج از حساب"

        /** AccessStateManager.kt — the flag the stored session carries. */
        const val KEY_IS_LOGGED_IN = "is_logged_in"

        /** AccessStateManager.kt — the address that flag belongs to. */
        const val KEY_ACCOUNT_EMAIL = "account_email"

        /** AccessStateManager.kt — the prefs file the Drive session lives in. */
        const val AUTH_PREFS = "rialkhan_auth_prefs"

        /** Bounded, so a screen that never settles fails the test rather than hanging the suite. */
        const val TIMEOUT_MS = 10_000L
        const val LAUNCH_TIMEOUT_MS = 20_000L

        /** The Settings column is a long scroll; this is how far one is walked at most. */
        const val MAX_SWIPES = 14
    }

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var authPrefs: SharedPreferences

    @Before
    fun launchWithTheSessionAlreadyOnTheHandset() {
        authPrefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
        // The premise, read rather than assumed. No reset here on purpose: this class measures the
        // transition *out of* a session, so a signed-out handset is a wrong premise, not a state to be
        // tidied up. Key names only in the message — the address is the owner's and is masked wherever
        // it is printed (see `mask`).
        assertTrue(
            "this measurement needs a Drive session on record, and prefs hold ${authPrefs.all.keys}. " +
                "Sign in once on the handset, then re-run this class.",
            authPrefs.getBoolean(KEY_IS_LOGGED_IN, false) &&
                !authPrefs.getString(KEY_ACCOUNT_EMAIL, null).isNullOrBlank(),
        )
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeTheActivityAndLeaveTheStateThePressProduced() {
        // Nothing is restored: the state this test ends in *is* its result, and a teardown that put the
        // session back would hide a press that never ended it. Prefs are already empty because the
        // sign-out clears them; deleting the file here would make claim four above unfalsifiable.
        scenario.close()
    }

    /**
     * The transition the card has to follow: the row is pressed on the screen it sits on, and the same
     * card comes back holding no session — with the record on disk agreeing.
     */
    @Test
    fun pressingSignOutEndsTheRecordAndTheCardFollowsIt() {
        // Read before any press and only for comparisons; it is never written into an assertion message.
        val recorded = authPrefs.getString(KEY_ACCOUNT_EMAIL, null).orEmpty()
        openBackupCard()

        // ---- before: the card is showing the session ------------------------------------------
        ensureVisible(hasText(recorded, substring = true), "the banner naming the recorded account")
        assertTrue(
            "the Drive card does not name the account on record («${mask(recorded)}»), so the press " +
                "below would be measured against a card that never showed the session it is about",
            nodesCarryingSubstring(recorded).isNotEmpty(),
        )
        assertTrue(
            "the no-session sentence is on screen while a session is on record, so the card is not " +
                "describing this moment: $NO_SESSION_HEAD",
            nodesCarryingSubstring(NO_SESSION_HEAD).isEmpty(),
        )

        val signOut = nodesCarrying(SIGN_OUT)
        assertEquals(
            "the sign-out row is not on screen exactly once although a session is on record. If prefs " +
                "name «${mask(recorded)}» and this row is still missing, the live Google session is gone " +
                "while the record still names it — sign in again on the handset and re-run.",
            1,
            signOut.size,
        )
        assertFalse("the sign-out row must be pressable: ${disabledReport(signOut)}", isDisabled(signOut[0]))

        val beforeRows = driveRows()
        beforeRows.forEach { (label, nodes) ->
            assertEquals("«$label» must be exactly one node", 1, nodes.size)
            assertFalse(
                "with a session held, «$label» must be pressable — otherwise the change measured below " +
                    "is a value that never moved: ${disabledReport(nodes)}",
                isDisabled(nodes[0]),
            )
        }

        // ---- the press -------------------------------------------------------------------------
        ensureVisible(hasText(SIGN_OUT, substring = false), "the sign-out row")
        rule.onAllNodes(hasText(SIGN_OUT, substring = false))[0].performClick()

        // ---- after: the card follows, on the screen the press left the person on -----------------
        rule.waitUntil(TIMEOUT_MS) { nodesCarryingSubstring(NO_SESSION_HEAD).isNotEmpty() }

        assertEquals(
            "the sign-out row must be gone once the record holds no session, or the card is still " +
                "offering an action it has already performed",
            0,
            nodesCarrying(SIGN_OUT).size,
        )
        assertTrue(
            "with no session the card must offer the sign-in control again: $GOOGLE_SIGN_IN",
            nodesCarrying(GOOGLE_SIGN_IN).isNotEmpty(),
        )
        // The rows are shut, not removed: the card says which button buys the session back next to rows
        // that explain what the session is for, and a vanished row would leave nothing to explain.
        val afterRows = driveRows()
        afterRows.forEach { (label, nodes) ->
            assertEquals("«$label» must still be drawn after sign-out, shut rather than removed", 1, nodes.size)
            assertTrue(
                "after sign-out «$label» must not be pressable: ${disabledReport(nodes)}",
                isDisabled(nodes[0]),
            )
        }
        // The rest of the same card is untouched: local backup never needed an account, and the press
        // was a change of session, not a navigation away from this screen.
        val local = nodesCarrying(LOCAL_WRITE) + nodesCarrying(LOCAL_RESTORE)
        assertEquals("the two local rows must both still be drawn", 2, local.size)
        local.forEach { node ->
            assertFalse(
                "local backup needs no session and must stay pressable: ${disabledReport(listOf(node))}",
                isDisabled(node),
            )
        }

        // ---- the record itself, through the API the app reads at launch -------------------------
        assertFalse(
            "the stored session survived the press, so the next launch would restore it: " +
                "${authPrefs.all.keys}",
            authPrefs.getBoolean(KEY_IS_LOGGED_IN, false),
        )
        assertTrue(
            "the stored address survived the press, so the card would name «${mask(recorded)}» again on " +
                "the next launch",
            authPrefs.getString(KEY_ACCOUNT_EMAIL, null).orEmpty().isBlank(),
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
    }

    /** The two Drive rows as they are on screen *now* — re-read on every call, never cached. */
    private fun driveRows(): List<Pair<String, List<SemanticsNode>>> = listOf(
        DRIVE_SEND to nodesCarrying(DRIVE_SEND),
        DRIVE_RESTORE to nodesCarrying(DRIVE_RESTORE),
    )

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
            "click-action=${nodes.count { it.config.contains(SemanticsActions.OnClick) }}"

    /** An address is never printed whole: only the domain and one letter of the local part survive. */
    private fun mask(email: String): String {
        val at = email.indexOf('@')
        return if (at > 0) email.first() + "***" + email.substring(at) else "***"
    }

    /**
     * The Settings column is one long `verticalScroll`, so a node can exist in semantics while sitting
     * below the fold — and `performClick()` is hit-tested at the node's real coordinates. Swipe until it
     * is on screen, bounded so a broken layout fails the test instead of spinning.
     */
    private fun ensureVisible(matcher: SemanticsMatcher, what: String) {
        if (isDisplayed(matcher)) return
        runCatching { rule.onAllNodes(matcher)[0].performScrollTo() }
        var swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        // One step is a half-screen drag over a long column, so the row can sail past the top; come back
        // down the same way before declaring it unreachable.
        swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("$what never came on screen: $matcher", isDisplayed(matcher))
    }

    /**
     * Displayed means "inside the viewport", read off the node's own bounds: two nodes carry the
     * Settings tab's own label, so `assertIsDisplayed` would refuse the matcher as ambiguous.
     */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val viewport = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b = node.boundsInRoot
            // The empty-rect guard is load-bearing (measured on the handset 2026-10-17): `boundsInRoot`
            // is the *clipped* box, so a row below the fold of its scroll container answers
            // `Rect(0,0,0,0)` — and zero passes every comparison below, which would make this say "on
            // screen" for a node it never looked at and turn `ensureVisible` into a no-op.
            b.width > 0f && b.height > 0f &&
                b.top >= 0f && b.bottom <= viewport.height &&
                b.left >= 0f && b.right <= viewport.width
        }
    }
}
