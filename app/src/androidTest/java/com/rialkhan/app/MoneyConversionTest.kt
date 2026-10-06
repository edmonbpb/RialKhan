package com.rialkhan.app

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
 * digits on the keypad alone (`ManualInputScreen.kt:144` reads the field, `MainViewModel.kt:503`
 * decides what to do with it).
 *
 * The expectation for every figure is computed *here* from the engine's rule — Toman = Rial / 10,
 * with the sub-Toman residue written after a Persian decimal point — and not read out of
 * `PersianNumberUtil`: a test that calls the code under test to build its own expectation proves
 * nothing. Grouping is an ASCII `,` and the decimal is U+066B `٫`, because that is exactly what the
 * production pair `formatWithCommas` + `persianDecimalDigits` yields (`UiKit.kt:199`, `UiKit.kt:213`).
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class MoneyConversionTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    private companion object {
        /** LoginScreen.kt:247 — the only door this class needs. */
        const val GUEST_DOOR = "ورود به عنوان مهمان"

        /** ManualInputScreen.kt:231 — proves the manual converter, and only it, is on screen. */
        const val SCREEN_HINT = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید"

        /** ManualInputScreen.kt:360 — what stands where the equivalent appears while the field is empty. */
        const val NO_AMOUNT_PLACEHOLDER = "برای مشاهده معادل، ابتدا مبلغی وارد کنید"

        /** ManualInputScreen.kt:441 — the type/paste field, the one input path that does not clamp. */
        const val AMOUNT_FIELD_LABEL = "تایپ یا چسباندن مبلغ"

        /** FloatingFinancialIsland.kt:159 — the residue line, split around the figure it prints. */
        const val RESIDUE_PREFIX = "باقی‌مانده: "

        /** FloatingFinancialIsland.kt:159 — the unit and half-Toman caption of that same line. */
        const val RESIDUE_SUFFIX = " ریال (نیم‌تومان‌ها)"

        const val AUTH_PREFS = "rialkhan_auth_prefs"
        const val TIMEOUT_MS = 10_000L
        const val MAX_SWIPES = 14

        /** U+06F0…U+06F9 are the Persian digits this app prints. */
        val PERSIAN_DIGITS = '\u06F0'..'\u06F9'

        /** U+066B, the Persian decimal separator T-27 put under the sub-Toman residue. */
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
        ensureVisible(hasText(GUEST_DOOR))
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
     * T-6 / T-9 — the Rial the keypad typed and the Toman the card prints are one money, ten to
     * one, with the five-Rial residue shown instead of dropped.
     */
    @Test
    fun keypadAmountIsPrintedAsRialAndAsItsExactTenth() {
        val rial = 1_250_005L
        ensureVisible(hasText(NO_AMOUNT_PLACEHOLDER, substring = false))
        rule.onNodeWithText(NO_AMOUNT_PLACEHOLDER).assertIsDisplayed()

        // Every digit comes off the keypad, so what is on screen is what a user typed. Pressing the
        // keys walks the page downward, so the walk back to the top happens before anything above the
        // keypad is asserted — `ensureVisible` only scrolls one way.
        "1250005".forEach { digit -> pressKey(digit) }
        scrollToTop()

        // The echo of the field is in the unit the field is in — Rial — and it is built from the same
        // parsed number the converter was handed (ManualInputScreen.kt:144), so it is the Rial side
        // of the relation rather than a second copy of the test's own arithmetic.
        val rialFigure = persianGrouped(rial)
        ensureVisible(hasText(rialFigure))
        assertTrue("the rial figure is off screen", isDisplayed(hasText(rialFigure, substring = false)))
        rule.onNodeWithText(rialFigure, substring = false).assertTextEquals(rialFigure)
        val typedRial = parseFigure(figureOf(hasText(rialFigure))).first

        // Below the input card, the island prints the whole Toman alone and spells the sub-Toman
        // residue out in Rial (T-6); the card under it prints that same whole Toman with the residue
        // after a Persian decimal point: 1_250_005 Rial is 125_000.5 Toman. Each figure is read while
        // it is on screen, walking down the page once rather than scrolling back and forth.
        val wholeTomanFigure = persianGrouped(rial / 10L)
        ensureVisible(hasText(wholeTomanFigure))
        val shownWholeToman = parseFigure(figureOf(hasText(wholeTomanFigure)))

        val residueLine = RESIDUE_PREFIX + persianGrouped(rial % 10L) + RESIDUE_SUFFIX
        ensureVisible(hasText(residueLine))
        // Read off the same bounds witness the two figures above use, plus the exact string. The
        // framework's own `assertIsDisplayed` refused this line on the SM-A155F in the very same frame
        // where a dump showed it drawn at (356,1800)-(724,1849) — inside the viewport and well above
        // the bottom bar — so it is the check being disagreed with, not the row being hidden.
        assertTrue("the residue line is off screen", isDisplayed(hasText(residueLine, substring = false)))
        assertEquals(residueLine, figureOf(hasText(residueLine, substring = false)))

        val cardTomanFigure = wholeTomanFigure + PERSIAN_DECIMAL_POINT + persianGrouped(rial % 10L)
        ensureVisible(hasText(cardTomanFigure))
        assertTrue("the toman card is off screen", isDisplayed(hasText(cardTomanFigure, substring = false)))
        val shownToman = parseFigure(figureOf(hasText(cardTomanFigure)))

        // The relation, read back off the nodes instead of restated from the test's own numbers.
        assertEquals("the field and the converter agree on one Rial amount", rial, typedRial)
        assertEquals("Toman is exactly a tenth of the Rial on screen", rial / 10L, shownToman.first)
        assertEquals("the sub-Toman residue is kept, not truncated", rial % 10L, shownToman.second)
        assertEquals(
            "ten whole Toman plus the residue is the Rial that was typed",
            typedRial,
            shownToman.first * 10L + shownToman.second,
        )
        assertEquals(shownToman.first, shownWholeToman.first)
    }

    /**
     * T-1 / T-9 — an eighteen-digit amount keeps every digit. The keypad clamps at fifteen
     * (`ManualInputScreen.kt:90`), so the long figure arrives through the field, which is documented
     * not to truncate a paste (`ManualInputScreen.kt:432`) — the same road a figure copied out of an
     * SMS takes.
     */
    @Test
    fun eighteenDigitAmountKeepsEveryDigitOnTheFigure() {
        val rial = 123_456_789_012_345_678L
        val figure = persianGrouped(rial)
        assertEquals("the witness carries 18 digits", 18, figure.count { it in PERSIAN_DIGITS })

        rule.onNodeWithText(AMOUNT_FIELD_LABEL).performTextInput("123456789012345678")

        // What is asserted here is the T-9 shape of the defect: the figure that reaches the Text at
        // all. A `TextOverflow` clip is paint-time, so the semantics string is the logical text
        // either way — the glyph-level half of T-1 still needs a screen capture, which stays manual.
        scrollToTop()
        ensureVisible(hasText(figure))
        assertTrue("the figure is off screen", isDisplayed(hasText(figure, substring = false)))
        rule.onNodeWithText(figure, substring = false).assertTextEquals(figure)
        val shown = figureOf(hasText(figure))
        figure.forEach { glyph ->
            assertTrue("'$glyph' missing from the amount figure '$shown'", shown.contains(glyph))
        }

        // The Toman side of the same eighteen digits, whole part and residue.
        val wholeToman = persianGrouped(rial / 10L)
        val cardToman = wholeToman + PERSIAN_DECIMAL_POINT + persianGrouped(rial % 10L)
        ensureVisible(hasText(cardToman))
        assertTrue("the toman card is off screen", isDisplayed(hasText(cardToman, substring = false)))
        val parsed = parseFigure(figureOf(hasText(cardToman)))
        assertEquals(rial, parsed.first * 10L + parsed.second)
        assertEquals(12_345_678_901_234_567L, parsed.first)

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

        val rialFigure = persianGrouped(rial)
        val cardTomanFigure =
            persianGrouped(rial / 10L) + PERSIAN_DECIMAL_POINT + persianGrouped(rial % 10L)

        listOf(rialFigure, cardTomanFigure).forEach { figure ->
            ensureVisible(hasText(figure))
            val shown = figureOf(hasText(figure))
            assertTrue("the figure '$shown' is empty", shown.isNotEmpty())
            assertTrue("no Latin digit may survive in '$shown'", shown.none { it in '0'..'9' })
            assertTrue("'$shown' carries no Persian digit", shown.any { it in PERSIAN_DIGITS })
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
        val shown: () -> Boolean = { runCatching { key.assertIsDisplayed() }.isSuccess }
        var swipes = 0
        while (!shown() && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        swipes = 0
        while (!shown() && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        if (runCatching { key.assertIsDisplayed() }.isFailure) {
            // One dump of the tree tells whether the page scrolled at all or the key simply is not
            // in the semantics tree; without it this failure is a guess.
            runCatching { rule.onRoot().printToLog("RKTEST") }
        }
        key.assertIsDisplayed().performClick()
    }

    /**
     * The gate and the manual screen are each one long `verticalScroll` Column, so a node can exist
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

    /**
     * Walks back to the top of the manual screen, bounded like `ensureVisible`: the screen anchors
     * the input card at the top and the keypad at the bottom, so a test that pressed keys has to
     * come back up before it can assert what the top of the screen shows.
     */
    private fun scrollToTop() {
        var swipes = 0
        while (!isDisplayed(hasText(SCREEN_HINT, substring = false)) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("the top of the manual screen never came back on screen", isDisplayed(hasText(SCREEN_HINT, substring = false)))
    }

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

    /**
     * Persian digits with the Persian grouping mark — the screen's rule since B-16. `grouped` builds
     * the engine's ASCII-comma string, because that is the rule worth pinning here; the mark is then
     * swapped the same way the app swaps it.
     */
    private fun persianGrouped(value: Long): String =
        persianDigits(grouped(value)).replace(',', '٬')

    private fun persianDigits(value: String): String = buildString {
        value.forEach { c -> append(if (c in '0'..'9') '۰' + (c - '0') else c) }
    }

    private fun persianDigits(value: Char): String = persianDigits(value.toString())

    private fun grouped(value: Long): String = buildString {
        val digits = value.toString()
        val head = (digits.length - 1) % 3 + 1
        append(digits, 0, head)
        var i = head
        while (i < digits.length) {
            append(',')
            append(digits, i, i + 3)
            i += 3
        }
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
