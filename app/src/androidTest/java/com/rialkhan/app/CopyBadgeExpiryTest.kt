package com.rialkhan.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T-28 — the copy confirmation is a moment, not a lifetime.
 *
 * «کپی شد» used to latch: after the first copy the button kept announcing a confirmed copy forever,
 * even once the amount had changed and even when nothing new had been copied. The fix retires it with
 * a coroutine `delay(1_600)` (FloatingFinancialIsland.kt:81-86) under a label that reads that state
 * (FloatingFinancialIsland.kt:174's `label`), so this test presses the button and proves both halves: the
 * confirmation is drawn, and after its lifetime it is gone and the idle caption is back.
 *
 * **Why the clock is driven by hand.** The badge lives 1600ms of *composition* time, not of wall
 * time, and the only clock that moves it is `MainTestClock`. With the clock running free, idleness
 * pumps frames until Compose has nothing frame-driven to do, so whether the badge is still up when the
 * first assertion reads the tree depends on what else on the screen is animating — and a `delay` that
 * does get carried to its deadline during that pumping clears the badge before anything has read it.
 * With wall-clock waiting the case is worse: one uiautomator frame costs about 5s on the SM-A155F
 * (measured), longer than the badge's whole life, so polling could never observe it — and
 * `assertDoesNotExist` on a badge that was never there passes. So: `autoAdvance = false`, and the
 * clock is advanced only by this test, one 16ms frame at a time.
 *
 * **Why the press is aimed at the icon, not at the caption.** `IslandAction` composes a `Column` of
 * `IconButton` (whose `Icon` carries the label as its content description) with the caption `Text`
 * *below* it (FloatingFinancialIsland.kt:207-222), so the caption is a sibling of the button, not its
 * child. `hasText("کپی")` therefore matches the caption and `hasClickAction()` matches the button, and
 * asking for both on one node asks for a node this screen does not build — measured, it matches zero.
 * And in this Compose version `performClick()` is only a tap injected at the centre of the node it is
 * given (`Actions.android.kt`: `performClickImpl() = performTouchInput { click() }`); it never walks up
 * to an ancestor's click action. A click handed to the caption taps the blank strip under the button,
 * the state is never written, and a test that then only asserts absence passes for the wrong reason.
 * `hasContentDescription("کپی")` matches the button's own merged node, whose centre is inside the 48dp
 * touch target, so the tap lands where a finger lands — the same handle `HistoryPersistenceTest`
 * presses a history row's delete button with on this phone.
 *
 * **Which copy control this premise belongs to (B-69).** The app has four copy controls and this test
 * stands in front of exactly one of them. `کپی در کلیپ‌بورد` belongs to the amount card that only the
 * scan tab builds (`GlassComponents.kt`'s `PersianAmountCard`), `کپی متن رسید در کلیپ‌بورد` to the raw-text
 * panel (`CopyActionFa`), `کپی مبلغ` = a row's `contentDescription` (`HistoryScreen.kt:585`), and the
 * history *header's* copy button was removed by register row B-52. This case never leaves the manual
 * tab — it types into `AMOUNT_FIELD_LABEL`, the `label` only `ManualInputScreen.kt` (the field labelled «تایپ یا چسباندن مبلغ») has — so the
 * control its premise belongs to is the island's own, labelled «کپی» until the confirmation expires
 * (`FloatingFinancialIsland.kt:172-179`, the icon description at `:218`). Row B-69 measured the press
 * reaching nothing, and two things can intercept a tap that this class now removes before it presses
 * anything: the soft keyboard the type step opens is a second window over the island, and the bottom
 * strip of this app's window is the Scaffold's navigation bar, which the framework paints over the
 * scroll content. So the keyboard is dismissed before the walk, and "on screen" is measured against
 * the scroll container rather than the window (see [tappableArea]). Neither is a reason to pass: if the
 * control is missing, or the badge still never appears after the press, the case says so and stops.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class CopyBadgeExpiryTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    private companion object {
        const val AMOUNT_FIELD_LABEL = "تایپ یا چسباندن مبلغ"

        /** FloatingFinancialIsland.kt:174 — the caption and icon description `label`, before the press. */
        const val COPY_IDLE = "کپی"

        /** FloatingFinancialIsland.kt:174 — the `label` both read while the confirmation is up. */
        const val COPY_CONFIRMED = "کپی شد"

        const val TIMEOUT_MS = 10_000L

        /** FloatingFinancialIsland.kt:83 — the `delay` that retires the confirmation. */
        const val BADGE_LIFETIME_MS = 1_600L

        /** How long the confirmation is still held to be up, comfortably inside its lifetime. */
        const val STILL_UP_AFTER_MS = 200L

        /** How far past the lifetime the clock is wound before the absence is allowed to be read. */
        const val EXPIRY_MARGIN_MS = 500L

        /**
         * Frames pumped while waiting for one half of the change, bounded so a press that never lands
         * fails instead of spinning. This is a wall-clock bound, not a deadline the badge can
         * outrun: the `delay` is scheduled when `copied` is written, so virtual time spent before the
         * badge is first seen does not come off its life. 60 frames is a second of virtual time.
         */
        const val MAX_FRAMES = 60

        const val MAX_SWIPES = 14
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun launchIntoTheManualTab() {
        // No door to tap and nothing to dismiss: the sign-in gate was removed on 2026-10-17
        // (docs/reports/raw/no-login-gate-contract-2026-10-17.md), so the launch lands inside the Scaffold
        // `MainActivity.kt:99-113` builds unconditionally, on `AppScreen.MANUAL`
        // (MainViewModel.kt) — the tab whose floating island carries the copy control under test.
        // The session reset went with the gate it was written for. This class presses one copy button and
        // writes nothing — no row, no file, no Drive call — so which session the handset holds is not one
        // of its premises, and clearing the owner's sign-in from here was a cost the gate no longer needs.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntilExactlyOneExists(hasText(AMOUNT_FIELD_LABEL), TIMEOUT_MS)
    }

    @After
    fun closeTheApp() {
        scenario.close()
    }

    @Test
    fun theCopyConfirmationAppearsAndThenExpires() {
        val idle = hasText(COPY_IDLE, substring = false)
        val confirmed = hasText(COPY_CONFIRMED, substring = false)
        val copyButton = hasContentDescription(COPY_IDLE)

        rule.onNodeWithText(AMOUNT_FIELD_LABEL).performTextInput("250000")

        // B-69 — two things stand between this press and the island, and both are removed before the
        // clock is touched, so a badge that still fails to appear means the control, not the reach.
        // (1) The keyboard: `performTextInput` focuses the field, which opens the soft keyboard, and the
        // keyboard is a second window over the lower half of this one; a tap injected at the island
        // button's own coordinates can be taken by that window instead, leaving `copied` unwritten.
        // `HistoryPersistenceTest` dismisses the keyboard before it presses anything on this very
        // screen (its `saveConversion`, the step register row B-67 put in), so the call below is the
        // sibling class's own answer rather than a new invention. The island does not go away with it:
        // the amount is the field's value, not the keyboard's, so both halves of the premise are still
        // read after this call.
        // (2) The bottom bar — see [tappableArea], which is what "on screen" is measured against now.
        Espresso.closeSoftKeyboard()

        // Both halves of the screen exist before the clock is touched: the caption is what is read,
        // the button is what is pressed, and neither assertion is left to guess about the other.
        rule.waitUntilExactlyOneExists(idle, TIMEOUT_MS)

        // Counted here rather than left to the framework's own "expected exactly one node", so a manual
        // tab that stopped building the island's copy button names the control that is missing — and
        // stops, instead of walking into an expiry check that a never-reachable badge would pass.
        val copyNodes = rule.onAllNodes(copyButton).fetchSemanticsNodes().size
        assertTrue(
            "the manual tab has no copy control to press: $copyNodes nodes carry the island icon's " +
                "description «$COPY_IDLE» (the button FloatingFinancialIsland's IslandAction builds, icon " +
                "description on its own line). " + whereIsIt(copyButton) + " — the badge expiry below cannot be " +
                "earned without a press, so this case fails here rather than passing on a confirmation " +
                "it never reached.",
            copyNodes > 0,
        )

        // A tap is hit-tested at the node's real coordinates, so the button has to be inside the
        // tappable area; the manual screen is one long `verticalScroll` column and a node can sit in
        // semantics below the fold, or inside the window but under the navigation bar. This walk runs
        // with the clock still free, because a fling is frame-driven and it must be allowed to settle.
        ensureVisible(copyButton, "the island's copy button")

        // Fail here, loudly and with a named cause, rather than downstream: if the node carrying the
        // icon's description is not the clickable one, the press below taps nothing and the only thing
        // this test would then have proved is that the badge is absent.
        rule.onNode(copyButton).assertHasClickAction()
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.onNode(copyButton).performClick()

        // (1) The confirmation is drawn. Nothing but this test's own frames can move the badge from
        // «کپی» to «کپی شد», so the frame count is the witness that the press landed at all.
        var appearedAfterFrames = 0
        while (appearedAfterFrames < MAX_FRAMES && !exists(confirmed)) {
            rule.mainClock.advanceTimeByFrame()
            appearedAfterFrames++
        }
        assertTrue(
            "«$COPY_CONFIRMED» never appeared after the press on the island's own copy control " +
                "(«$COPY_IDLE» icon, IslandAction's own label): $appearedAfterFrames frames were " +
                "pumped, which is ${appearedAfterFrames * 16}ms of virtual time and so less than the " +
                "${BADGE_LIFETIME_MS}ms the confirmation lasts — the tap never reached the copy button, " +
                "and the expiry below would have been vacuous",
            exists(confirmed),
        )
        // The same caption flipped, it was not joined by a second one: «کپی» is off the screen while
        // the confirmation is up.
        rule.onNode(idle).assertDoesNotExist()

        // (2) Still up 200ms into its life. Without this, an absent badge at the end would be equally
        // consistent with a confirmation that was never drawn or that cleared on the next frame.
        rule.mainClock.advanceTimeBy(STILL_UP_AFTER_MS)
        assertTrue(
            "«$COPY_CONFIRMED» was already gone only ${STILL_UP_AFTER_MS}ms into the " +
                "${BADGE_LIFETIME_MS}ms it is supposed to last",
            exists(confirmed),
        )

        // (3) Gone. The write that clears the badge happens inside `advanceTimeBy`, and on Android the
        // snapshot is only committed by a message posted on the main thread, so the composition that
        // reads it needs a frame after the jump rather than during it.
        rule.mainClock.advanceTimeBy(BADGE_LIFETIME_MS + EXPIRY_MARGIN_MS)
        var clearedAfterFrames = 0
        while (clearedAfterFrames < MAX_FRAMES && exists(confirmed)) {
            rule.mainClock.advanceTimeByFrame()
            clearedAfterFrames++
        }
        assertTrue(
            "«$COPY_CONFIRMED» was still on screen after the clock was wound past its " +
                "${BADGE_LIFETIME_MS}ms lifetime ($clearedAfterFrames extra frames pumped) — " +
                "the confirmation latches again",
            !exists(confirmed),
        )
        rule.onNodeWithText(COPY_CONFIRMED, substring = false).assertDoesNotExist()
        rule.onNodeWithText(COPY_IDLE, substring = false).assertExists()

        // Leave the clock free for whatever the framework does between tests.
        rule.mainClock.autoAdvance = true
    }

    // ---- helpers ---------------------------------------------------------------------------

    /**
     * Existence read through a collection fetch, so that a missing node answers `false` instead of
     * throwing: this is the question the frame pumps above ask over and over.
     */
    private fun exists(matcher: SemanticsMatcher): Boolean =
        rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /**
     * Scrolls the node into the tappable area, bounded, exactly as the other classes on this phone do:
     * a node can exist in semantics while off screen, and a tap is hit-tested at its real coordinates.
     *
     * `what` names the control, because row B-69 could only quote
     * `SemanticsMatcher@e088689` from this line — which tells the next reader nothing.
     */
    private fun ensureVisible(matcher: SemanticsMatcher, what: String) {
        if (isDisplayed(matcher)) return
        // Ask the node's own scroll parent first: the manual tab does answer a scroll action
        // (`UiScroll.kt` drags exactly that node, and the phone dump of this tab shows one `ScrollView`),
        // so `performScrollTo` brings the control into the fold by itself. The swipe loop stays as the
        // fallback for a screen that answers with nothing.
        runCatching { rule.onAllNodes(matcher)[0].performScrollTo() }
        var swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("$what never came inside the tappable area — " + whereIsIt(matcher), isDisplayed(matcher))
    }

    /**
     * The box a node has to sit inside for a tap to reach it: the page's own scroll container when one
     * is on screen, the root's bounds otherwise.
     *
     * The root's bounds are the whole *window*, and the bottom strip of this app's window is the
     * Scaffold's navigation bar, which the framework paints over the screen content. A control parked
     * under it is inside the window and outside the page: a press injected at its centre lands on a tab
     * of the bottom bar instead, and the badge never appears.
     *
     * The widest scrollable wins, not the first one, so a screen with a small inner scroller of its own
     * is not judged against that inner box.
     */
    private fun tappableArea(): Rect {
        val scrollables = runCatching {
            rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().map { node -> node.boundsInRoot }
        }.getOrDefault(emptyList())
        return scrollables.maxByOrNull { it.width * it.height }
            ?: rule.onRoot().fetchSemanticsNode().boundsInRoot
    }

    /** Where the matched nodes actually sit, next to the area a tap can reach: the "found" half. */
    private fun whereIsIt(matcher: SemanticsMatcher): String {
        val area = tappableArea()
        val found = rule.onAllNodes(matcher).fetchSemanticsNodes().map { node ->
            val b: Rect = node.boundsInRoot
            "[${b.left.toInt()},${b.top.toInt()}][${b.right.toInt()},${b.bottom.toInt()}]"
        }
        return "the tappable area is " +
            "[${area.left.toInt()},${area.top.toInt()}][${area.right.toInt()},${area.bottom.toInt()}] " +
            "and the matcher holds ${found.size} node(s): " + found.joinToString(" | ")
    }

    /**
     * Displayed means "inside the tappable area", read off the node's own bounds: `assertIsDisplayed`
     * re-runs the matcher and refuses an ambiguous one, and it was measured on this phone refusing
     * nodes that were visibly drawn.
     */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val area = tappableArea()
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b: Rect = node.boundsInRoot
            b.top >= area.top && b.bottom <= area.bottom && b.left >= area.left && b.right <= area.right
        }
    }
}
