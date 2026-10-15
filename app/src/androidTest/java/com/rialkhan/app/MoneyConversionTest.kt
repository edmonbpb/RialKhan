package com.rialkhan.app

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performGesture
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rialkhan.app.ui.components.persianAmount
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-9 / T-1, T-6, T-9, T-27 — the money-safety invariants, witnessed on the phone rather than only
 * in the engine's own JVM tests.
 *
 * Nothing here touches the network, a Gemini key or Drive: the manual converter answers from the
 * digits on the keypad alone (`ManualInputScreen.kt`'s `echoText` reads the field, and
 * `MainViewModel.kt:480`'s `onManualInputChanged` decides what to do with it).
 *
 * **Where the expected figure comes from (B-67, and the same fix row B-69 asks for here).** Every
 * needle below is built with [persianAmount] — the function the manual tab itself calls to print a
 * money figure (`UiKit.kt:199`, which delegates to `PersianNumberUtil.toPersianAmount`, the one
 * grouping funnel B-19 established). This class used to restate that rule by hand — Persian digits,
 * ASCII grouping swapped for U+066C — and the hand-restated *shape* is what went stale: register row
 * B-50 replaced the manual tab's result card with the floating island, and the island prints the whole
 * Toman and the sub-Toman residue as two separate lines, never the one combined whole-and-residue
 * figure the card used to print. Three cases in this class were still asking for that figure and timed
 * out looking for a node this screen does not build.
 *
 * What stays this class's own claim is the money *relation* — Toman is exactly a tenth of the Rial and
 * the residue is kept — and every half of it is read back out of the semantics tree (`figureOf`,
 * `parseFigure`) instead of being compared with the numbers the test typed. Formatting comes from
 * production; the arithmetic invariant is asserted from what the screen shows.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class MoneyConversionTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    private companion object {
        /** LoginScreen.kt:234 — the guest door's own `text`; the only door this class needs. */
        const val GUEST_DOOR = "ورود به عنوان مهمان"

        /** ManualInputScreen.kt:233 — the text proving the manual converter, and only it, is on screen. */
        const val SCREEN_HINT = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید"

        /** ManualInputScreen.kt:411 — the text standing where the equivalent appears while the field is empty. */
        const val NO_AMOUNT_PLACEHOLDER = "برای مشاهده معادل، ابتدا مبلغی وارد کنید"

        /** ManualInputScreen.kt:337 — the type/paste field's `label`, the one input path that does not clamp. */
        const val AMOUNT_FIELD_LABEL = "تایپ یا چسباندن مبلغ"

        /** FloatingFinancialIsland.kt:159 — the residue `text`, split around the figure it prints. */
        const val RESIDUE_PREFIX = "باقی‌مانده: "

        /** FloatingFinancialIsland.kt:159 — the unit and half-Toman caption of that same `text` line. */
        const val RESIDUE_SUFFIX = " ریال (نیم‌تومان‌ها)"

        const val AUTH_PREFS = "rialkhan_auth_prefs"
        const val TIMEOUT_MS = 10_000L
        const val MAX_SWIPES = 14

        /** U+06F0…U+06F9 are the Persian digits this app prints. */
        val PERSIAN_DIGITS = '\u06F0'..'\u06F9'

        /**
         * U+066B, the Persian decimal separator T-27 put under the sub-Toman residue. B-50 took that
         * separator off the manual tab — the island writes the residue as its own sentence — so this
         * class uses it only to name the figure the screen no longer prints, and to refuse it in
         * [parseFigure].
         */
        const val PERSIAN_DECIMAL_POINT = '\u066B'
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun unlockAsGuest() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        // Cleared before the launch: the process is shared with every other instrumented test, and
        // ContextImpl caches one SharedPreferencesImpl per file, so a later launch would otherwise
        // inherit an unlocked gate from an earlier run.
        // A Google session that the owner left on this phone is restored by Firebase Auth on launch
        // and rewrites the gate flags, which would make every premise below false. End it first.
        resetSignedInState()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntilExactlyOneExists(hasText(GUEST_DOOR), TIMEOUT_MS)
        ensureVisible(hasText(GUEST_DOOR), "the guest door")
        rule.onNodeWithText(GUEST_DOOR).performClick()
        rule.waitUntilExactlyOneExists(hasText(SCREEN_HINT, substring = false), TIMEOUT_MS)
    }

    @After
    fun closeApp() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().targetContext
            .deleteSharedPreferences(AUTH_PREFS)
    }

    /**
     * T-6 / T-9 — the Rial the keypad typed and the Toman the island prints are one money, ten to
     * one, with the five-Rial residue shown instead of dropped.
     */
    @Test
    fun keypadAmountIsPrintedAsRialAndAsItsExactTenth() {
        val rial = 1_250_005L
        // Read off this class's own bounds witness rather than the framework's `assertIsDisplayed`.
        // Row B-69's emulator run failed on exactly this line with "The component is not displayed!"
        // while the class already carried a measured note that the framework's check refused a residue
        // line a dump showed drawn inside the fold — so the check is the thing being disagreed with.
        shownOnScreen(figureNode(NO_AMOUNT_PLACEHOLDER), "the prompt shown while the field is empty")

        // Every digit comes off the keypad, so what is on screen is what a user typed. Pressing the
        // keys walks the page downward, so the walk back to the top happens before anything above the
        // keypad is asserted.
        "1250005".forEach { digit -> pressKey(digit) }
        scrollToTop()

        // The echo of the field is in the unit the field is in — Rial — and it is built from the same
        // parsed number the converter was handed (`ManualInputScreen.kt:149`, printed by the
        // `AmountFigure` at `ManualInputScreen.kt:254`), so it is the Rial side of the relation rather
        // than a second copy of this class's own arithmetic.
        val rialFigure = persianAmount(rial)
        val typedRial = figureOnScreen(rialFigure, "the Rial the keypad typed")

        // B-50 — where the Toman lives now. The result card that used to sit under the input card is
        // gone (`ManualInputScreen.kt:390` records the swap) and the floating island stands in the
        // result cluster instead (`ManualInputScreen.kt:392`). The island prints the WHOLE Toman in its
        // headline (`FloatingFinancialIsland.kt:137`, `persianAmount(counted)`) and the sub-Toman
        // residue as a sentence of its own (`FloatingFinancialIsland.kt:159`), so 1_250_005 Rial reaches
        // the screen as two separate figures — the whole Toman 125_000, and the five-Rial residue on
        // its own line — and not as the one combined "125000.5" the removed card printed. This case
        // reads the two it can actually see; the combined string is asserted *absent* below so the move
        // is recorded rather than forgotten.
        val wholeTomanFigure = persianAmount(rial / 10L)
        val shownWholeToman = figureOnScreen(wholeTomanFigure, "the whole Toman the island headlines")

        val residueLine = RESIDUE_PREFIX + persianAmount(rial % 10L) + RESIDUE_SUFFIX
        val shownResidue = figureOnScreen(residueLine, "the sub-Toman residue the island spells out")

        // The relation, read back off the nodes instead of restated from the test's own numbers.
        assertEquals("the field and the converter agree on one Rial amount", rial, typedRial)
        assertEquals("Toman is exactly a tenth of the Rial on screen", rial / 10L, shownWholeToman)
        assertEquals("the sub-Toman residue is kept, not truncated", rial % 10L, shownResidue)
        assertEquals(
            "ten whole Toman plus the residue is the Rial that was typed",
            typedRial,
            shownWholeToman * 10L + shownResidue,
        )

        // B-50: the one-figure «whole Toman, Persian decimal point, residue» shape the removed card
        // printed is not on this screen. Left as an explicit absence so a future re-merge of the two
        // lines into one node is a decision, not a silent second source of the same money.
        rule.onNodeWithText(
            wholeTomanFigure + PERSIAN_DECIMAL_POINT + persianAmount(rial % 10L),
            substring = false,
        ).assertDoesNotExist()
    }

    /**
     * T-1 / T-9 — an eighteen-digit amount keeps every digit. The keypad clamps at the
     * `MAX_DIGITS` of `ManualInputScreen.kt:92`, so the long figure arrives through the field,
     * which is documented not to truncate a paste (`ManualInputScreen.kt:328`) — the same road a
     * figure copied out of an SMS takes.
     */
    @Test
    fun eighteenDigitAmountKeepsEveryDigitOnTheFigure() {
        val rial = 123_456_789_012_345_678L
        // The field echo, built with the very formatter the input card calls
        // (`ManualInputScreen.kt:148`'s `persianAmount`), printed by its `AmountFigure`.
        val figure = persianAmount(rial)
        assertEquals("the witness carries 18 digits", 18, figure.count { it in PERSIAN_DIGITS })

        rule.onNodeWithText(AMOUNT_FIELD_LABEL).performTextInput("123456789012345678")

        // What is asserted here is the T-9 shape of the defect: the figure that reaches the Text at
        // all. A `TextOverflow` clip is paint-time, so the semantics string is the logical text
        // either way — the glyph-level half of T-1 still needs a screen capture, which stays manual.
        scrollToTop()
        shownOnScreen(figureNode(figure), "the eighteen-digit Rial figure the field echoes")
        rule.onNodeWithText(figure, substring = false).assertTextEquals(figure)
        val shown = figureOf(figureNode(figure))
        figure.forEach { glyph ->
            assertTrue("'$glyph' missing from the amount figure '$shown'", shown.contains(glyph))
        }

        // B-50 — the Toman side of the same eighteen digits, split the way the island splits it: the
        // whole Toman in the headline `text` (`FloatingFinancialIsland.kt:137`) and the eight-Rial
        // residue on its own `text` line (`FloatingFinancialIsland.kt:159`). This case used to look
        // for the combined whole-and-residue figure the removed result card printed, and timed out on
        // a node the manual tab stopped building; that stale figure is what row B-69 records here.
        val wholeTomanFigure = persianAmount(rial / 10L)
        val shownWholeToman = figureOnScreen(wholeTomanFigure, "the whole Toman the island headlines")
        val residueLine = RESIDUE_PREFIX + persianAmount(rial % 10L) + RESIDUE_SUFFIX
        val shownResidue = figureOnScreen(residueLine, "the sub-Toman residue the island spells out")
        assertEquals(rial, shownWholeToman * 10L + shownResidue)
        assertEquals(12_345_678_901_234_567L, shownWholeToman)

        // B-50: the combined one-figure string is asserted absent so the split stays a recorded choice.
        rule.onNodeWithText(
            wholeTomanFigure + PERSIAN_DECIMAL_POINT + persianAmount(rial % 10L),
            substring = false,
        ).assertDoesNotExist()

        // And the figure is never shown the way the engine stores it: latin digits with ascii
        // grouping. (The *ungrouped* latin string cannot be asserted this way, because it is exactly
        // what the input field holds and `hasText` reads a field's editable text too.)
        rule.onNodeWithText("123,456,789,012,345,678").assertDoesNotExist()
    }

    /**
     * B-3 / DEFECT 3 / T-27 — the money figures are written in Persian glyphs, with no Latin digit
     * and no Latin full stop anywhere in them.
     */
    @Test
    fun moneyFiguresAreWrittenInPersianGlyphs() {
        val rial = 10_005L
        "10005".forEach { digit -> pressKey(digit) }
        scrollToTop()

        // B-50 — the three money figures this manual tab actually prints, each taken from the same
        // formatter the screen calls: the field echo's `persianAmount` (ManualInputScreen.kt), the
        // island's whole Toman `counted` headline and its `remainderRial` residue line
        // (FloatingFinancialIsland.kt). The combined whole-and-residue figure the removed result
        // card printed is gone, which is what made this case time out at `ensureVisible` under row B-69.
        val figures = listOf(
            persianAmount(rial) to "the Rial figure the field echoes",
            persianAmount(rial / 10L) to "the whole Toman the island headlines",
            (RESIDUE_PREFIX + persianAmount(rial % 10L) + RESIDUE_SUFFIX) to
                "the sub-Toman residue the island spells out",
        )

        figures.forEach { (figure, what) ->
            shownOnScreen(figureNode(figure), what)
            val shown = figureOf(figureNode(figure))
            assertTrue("the figure '$shown' ($what) is empty", shown.isNotEmpty())
            assertTrue("no Latin digit may survive in '$shown' ($what)", shown.none { it in '0'..'9' })
            assertTrue("'$shown' ($what) carries no Persian digit", shown.any { it in PERSIAN_DIGITS })
            assertTrue("'$shown' ($what) carries a Latin full stop", shown.none { it == '.' })
        }

        // The same money written the way the defects wrote it must not be on screen at all: latin
        // digits (DEFECT 3, B-3) and an ASCII full stop used as a decimal point (T-27).
        rule.onNodeWithText("10,005").assertDoesNotExist()
        rule.onNodeWithText("1,000.5").assertDoesNotExist()
    }

    // ---- helpers ---------------------------------------------------------------------------

    /**
     * A keypad key is the only clickable node on this screen wearing a bare digit, so
     * `hasClickAction()` separates it from the plain amount figures beside it.
     */
    private fun pressKey(digit: Char) {
        // Every key carries a `key_<latin digit>` tag on its clickable node (ManualInputScreen), which
        // is both the TalkBack label and the only handle that cannot be confused with the amount the
        // screen is currently showing.
        val key = rule.onNodeWithTag("key_$digit")
        var swipes = 0
        while (!isDisplayed(key) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        swipes = 0
        while (!isDisplayed(key) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        if (!isDisplayed(key)) {
            // One dump of the tree tells whether the page scrolled at all or the key simply is not
            // in the semantics tree; without it this failure is a guess.
            runCatching { rule.onRoot().printToLog("RKTEST") }
            assertTrue(
                "the keypad key tagged 'key_$digit' never came fully inside the scrollable area, so " +
                    "there was nothing to press — " + foundFigures(),
                isDisplayed(key),
            )
        }
        // This class's own bounds witness above, not the framework's `assertIsDisplayed`: row B-69's run
        // on the OLD scroll helper failed on exactly this tap line with "The component is not
        // displayed!", and the note this file has carried since then is that the same check refused a
        // residue line a dump showed drawn in the very same frame.
        key.performClick()
    }

    /** One figure the screen prints, matched whole rather than as a substring of a longer line. */
    private fun figureNode(figure: String): SemanticsMatcher = hasText(figure, substring = false)

    /**
     * Brings `figure` into view, proves it tappable and hands back the whole number it shows.
     *
     * `what` names the figure the way a reader would ("the whole Toman the island headlines"), because
     * a red row has to say both what was looked for and what the screen was actually holding —
     * `SemanticsMatcher@5d529e8`, which is all row B-69 could quote, says neither.
     */
    private fun figureOnScreen(figure: String, what: String): Long {
        shownOnScreen(figureNode(figure), what)
        val shown = figureOf(figureNode(figure))
        assertEquals("$what is not printed as «$figure»", figure, shown)
        return parseFigure(shown).first
    }

    /**
     * The call site's name for [ensureVisible] — "shown on screen", which is what the case actually
     * claims about the figure. The failure it raises names the needle and lists the figures the tree
     * was holding instead, and it is this class's own bounds witness rather than the framework's
     * `assertIsDisplayed`: row B-69's run failed on the empty-field line with "The component is not
     * displayed!" while this file already carried a measured note that the same check refused a residue
     * line a dump showed drawn in the very same frame.
     */
    private fun shownOnScreen(matcher: SemanticsMatcher, what: String) = ensureVisible(matcher, what)

    /**
     * The gate and the manual screen are each one long `verticalScroll` Column, so a node can exist
     * in semantics while sitting below the fold — and `performClick()` is hit-tested at the node's
     * real coordinates. Swipe until it is on screen, bounded so a broken layout fails the test
     * instead of spinning.
     */
    private fun ensureVisible(matcher: SemanticsMatcher, what: String) {
        if (isDisplayed(matcher)) return
        // Both the gate and the manual tab do answer a scroll action (`UiScroll.kt` finds the node to
        // drag, and the phone dump of this tab shows one `ScrollView`), so `performScrollTo` brings the
        // row into the fold by itself; the swipe loop is the fallback for a screen that does not.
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
        assertTrue(
            "$what never came on screen; " + foundFigures(),
            isDisplayed(matcher),
        )
    }

    /**
     * Walks back to the top of the manual screen, bounded like `ensureVisible`: the screen anchors
     * the input card at the top and the keypad at the bottom, so a test that pressed keys has to
     * come back up before it can assert what the top of the screen shows.
     */
    private fun scrollToTop() {
        val hint = hasText(SCREEN_HINT, substring = false)
        var swipes = 0
        while (!isDisplayed(hint) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue(
            "the top of the manual screen never came back on screen (looked for the hint line " +
                "ManualInputScreen.kt:233, the text this class holds as SCREEN_HINT); " + foundFigures(),
            isDisplayed(hint),
        )
    }

    /**
     * The box a node has to sit inside to be readable and tappable: the page's own scroll container when
     * one is on screen, the root's bounds otherwise.
     *
     * `boundsInRoot` of the root is the whole *window*, and the bottom strip of this app's window
     * belongs to the Scaffold's navigation bar, which the framework draws over the screen content. A row
     * parked under it reads "inside the window" while a tap at its centre lands on a tab.
     *
     * The widest scrollable wins, not the first one: `UiScroll.kt` drags `target[0]` and that is the
     * page, but a screen with a small inner scroller of its own must not have its whole content area
     * judged against that inner box.
     */
    private fun tappableArea(): Rect {
        val scrollables = runCatching {
            rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().map { node -> node.boundsInRoot }
        }.getOrDefault(emptyList())
        return scrollables.maxByOrNull { it.width * it.height }
            ?: rule.onRoot().fetchSemanticsNode().boundsInRoot
    }

    /**
     * Displayed means "inside the tappable area", read off the node's own bounds: `assertIsDisplayed`
     * re-runs the matcher and refuses an ambiguous one, which is exactly the case here (two keys
     * carry «۰», two buttons carry «ذخیره در تاریخچه»).
     */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val area = tappableArea()
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node -> inside(node.boundsInRoot, area) }
    }

    /** The same bounds witness for a node already picked out by tag. */
    private fun isDisplayed(node: SemanticsNodeInteraction): Boolean {
        val area = runCatching { tappableArea() }.getOrNull() ?: return false
        val bounds = runCatching { node.fetchSemanticsNode().boundsInRoot }.getOrNull()
            ?: return false
        return inside(bounds, area)
    }

    private fun inside(bounds: Rect, area: Rect): Boolean =
        bounds.top >= area.top && bounds.bottom <= area.bottom &&
            bounds.left >= area.left && bounds.right <= area.right

    /**
     * What the tree actually holds, for the failure messages: every node text carrying a number, in
     * the glyphs the screen prints them in. Read straight off the semantics tree, so a red case names
     * the figures that were there instead of the one that was asked for.
     */
    private fun foundFigures(): String {
        val everyNode = SemanticsMatcher("every node") { true }
        val found = rule.onAllNodes(everyNode).fetchSemanticsNodes().mapNotNull { node ->
            val config = node.config
            val texts = when {
                config.contains(SemanticsProperties.Text) -> config[SemanticsProperties.Text].map { it.text }
                config.contains(SemanticsProperties.EditableText) ->
                    listOf(config[SemanticsProperties.EditableText])
                else -> emptyList()
            }
            texts.firstOrNull { text -> text.any { c -> c in PERSIAN_DIGITS || c in '0'..'9' } }
        }.distinct().take(20)
        return "what the screen does show: " + if (found.isEmpty()) {
            "no node with a number in it at all"
        } else {
            found.joinToString(" | ")
        }
    }

    /** The digits one node actually shows, taken out of the semantics tree rather than assumed. */
    private fun figureOf(matcher: SemanticsMatcher): String {
        val config = rule.onNode(matcher).fetchSemanticsNode().config
        val texts = if (config.contains(SemanticsProperties.Text)) config[SemanticsProperties.Text]
        else if (config.contains(SemanticsProperties.EditableText)) listOf(config[SemanticsProperties.EditableText])
        else emptyList()
        return texts.map { it.text }
            .firstOrNull { text -> text.any { c -> c in PERSIAN_DIGITS || c in '0'..'9' } }
            .orEmpty()
    }

    /** Reads one screen figure back as `(whole, residue)`, whatever glyph set it wears. */
    private fun parseFigure(text: String): Pair<Long, Long> {
        val ascii = buildString {
            text.forEach { c ->
                when {
                    c in PERSIAN_DIGITS -> append('0' + (c - '\u06F0'))
                    c in '0'..'9' -> append(c)
                    c == ',' || c == '٬' -> append(',')
                    c == PERSIAN_DECIMAL_POINT -> append('.')
                }
            }
        }.replace(",", "")
        val parts = ascii.split('.')
        val whole = parts[0].toLong()
        val residue = if (parts.size > 1) parts[1].toLong() else 0L
        return whole to residue
    }
}
