package com.rialkhan.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-9 / T-16 — a transaction saved from the manual screen reaches the local database, comes back on
 * the history tab with the same figures and the same note, survives both filters, and disappears when
 * its own delete button is pressed.
 *
 * The note field exists in `ManualInputScreen` as it was read for this suite
 * (`ManualInputScreen.kt:478`), so the «یادداشت: …» line is asserted rather than left as a TODO: the
 * note is written by `saveCurrentConversionToHistory` through `historyNoteOrNull`
 * (MainViewModel.kt:1056) and printed by HistoryScreen.kt:517.
 *
 * Nothing here assumes the phone's history is empty — it is the owner's real data. Every assertion is
 * about figures this suite wrote itself, and the note search is used to isolate the new row so a
 * pre-existing receipt cannot make the delete button ambiguous.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class HistoryPersistenceTest {

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    private companion object {
        /** LoginScreen.kt:247 */
        const val GUEST_DOOR = "ورود به عنوان مهمان"

        /** ManualInputScreen.kt:231 — the manual converter is on screen. */
        const val SCREEN_HINT = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید"

        /** ManualInputScreen.kt:441 */
        const val AMOUNT_FIELD_LABEL = "تایپ یا چسباندن مبلغ"

        /** ManualInputScreen.kt:484 — the note that becomes the row's `notes` column. */
        const val NOTE_FIELD_LABEL = "یادداشت (اختیاری)"

        /**
         * ManualInputScreen.kt:528. The invoice card's own save control carries the identical label
         * (AdvancedInvoiceCard.kt:451), so on any screen with a positive amount there are two nodes
         * with this text; `clickConverterSaveButton` ties the click to the one that is first in the
         * semantics tree, which is the converter's (composed at ManualInputScreen.kt:501 against the
         * card at :542).
         */
        const val SAVE_BUTTON = "ذخیره در تاریخچه"

        /** AppScreen.kt:26 — the history tab in the bottom bar. */
        const val TAB_HISTORY = "تاریخچه"

        /** HistoryScreen.kt:517 — the prefix the row prints in front of its stored note. */
        const val NOTE_PREFIX = "یادداشت: "

        /**
         * HistoryScreen.kt:496 — the unit printed after the row's Rial figure. Copied with its
         * leading space, which is how the production template `"$formattedRialFa ریال"` spells it.
         */
        const val RIAL_UNIT_SUFFIX = " ریال"

        /**
         * HistoryScreen.kt:131 — the header count of the *filtered* list, for one row. The digit is
         * the engine's own `toPersianDigits(size)`, so it is built here rather than pasted.
         */
        const val COUNT_SUFFIX = " مورد ذخیره شده"

        /** HistoryScreen.kt:587 — the content description of a row's own delete button. */
        const val DELETE_ROW_ACTION = "حذف این مورد"

        /** HistoryScreen.kt:204 — clears the search field. */
        const val CLEAR_SEARCH_ACTION = "پاک کردن جستجو"

        /** HistoryScreen.kt:709 — the empty state, reached when the filtered list has nothing left. */
        const val EMPTY_HISTORY = "تاریخچه خالی است"

        /** HistoryScreen.kt:231, :237, :243 — the type filter chips. */
        const val CHIP_ALL = "همه"

        const val CHIP_SCAN = "اسکن"
        const val CHIP_MANUAL = "دستی"

        const val AUTH_PREFS = "rialkhan_auth_prefs"

        /** AppDatabase.kt:35 */
        const val DB_NAME = "rialkhan.db"

        /** HistoryItemEntity.kt:12 */
        const val HISTORY_TABLE = "history_items"

        /** HistoryItemEntity.kt:44 */
        const val NOTES_COLUMN = "notes"

        const val TIMEOUT_MS = 10_000L
        const val MAX_SWIPES = 14

        /** Test data, never a production string: Latin-only so no RTL copy step can corrupt it. */
        const val NOTE_PROBE = "b9probe"
        const val NOTE_FILTER = "b9filter"
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun unlockAsGuest() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        // Cleared before the launch, because the gate survives in SharedPreferences and the
        // instrumented run shares one process with every test that ran before it.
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
    fun removeWhatThisRunWrote() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().targetContext.deleteSharedPreferences(AUTH_PREFS)
        deleteProbeRows()
    }

    @Test
    fun savedConversionSurvivesReopenAndIsFilteredByItsNote() {
        val rial = 987_654_321L
        saveConversion(rial, NOTE_PROBE)
        openHistoryTab()

        // The row prints the Toman with its sub-Toman residue (HistoryScreen.kt:401, T-6), the Rial it
        // was stored as (HistoryScreen.kt:496), and the note (HistoryScreen.kt:517).
        val tomanFigure = tomanFigureOf(rial)
        val rialLine = rialLineOf(rial)
        val noteLine = NOTE_PREFIX + NOTE_PROBE
        ensureVisible(hasText(tomanFigure))
        rule.onNodeWithText(tomanFigure).assertIsDisplayed()
        ensureVisible(hasText(rialLine))
        rule.onNodeWithText(rialLine).assertIsDisplayed()
        ensureVisible(hasText(noteLine))
        rule.onNodeWithText(noteLine).assertIsDisplayed()

        // Filtering by the note can only match a row whose note really reached the column, so being
        // left with exactly one card is the persistence witness and the filter witness at once.
        rule.onNode(hasSetTextAction()).performTextInput(NOTE_PROBE)
        rule.waitUntilExactlyOneExists(hasText(countOfOneRow()), TIMEOUT_MS)
        rule.onAllNodesWithText(noteLine).assertCountEquals(1)
        rule.onAllNodesWithText(tomanFigure).assertCountEquals(1)

        // With the filter down, this row's delete button is the only one on the screen.
        val deleteButton = hasContentDescription(DELETE_ROW_ACTION) and hasClickAction()
        ensureVisible(deleteButton)
        rule.onNode(deleteButton).performClick()
        rule.waitUntilDoesNotExist(hasText(noteLine), TIMEOUT_MS)

        ensureVisible(hasText(EMPTY_HISTORY))
        rule.onNodeWithText(EMPTY_HISTORY).assertIsDisplayed()

        // Drop the filter: the figures have to be gone from the table, not merely hidden by the query.
        val clearSearch = hasContentDescription(CLEAR_SEARCH_ACTION) and hasClickAction()
        ensureVisible(clearSearch)
        rule.onNode(clearSearch).performClick()
        rule.waitUntilDoesNotExist(hasText(tomanFigure), TIMEOUT_MS)
        rule.waitUntilDoesNotExist(hasText(rialLine), TIMEOUT_MS)
    }

    @Test
    fun typeFilterKeepsTheManualRowOutOfTheScanList() {
        val rial = 500_000_009L
        saveConversion(rial, NOTE_FILTER)
        openHistoryTab()

        val tomanFigure = tomanFigureOf(rial)
        // Isolate this run's row first, so a pre-existing scanned receipt cannot decide the outcome.
        rule.onNode(hasSetTextAction()).performTextInput(NOTE_FILTER)
        rule.waitUntilExactlyOneExists(hasText(countOfOneRow()), TIMEOUT_MS)

        clickChip(CHIP_MANUAL)
        ensureVisible(hasText(tomanFigure))
        rule.onNodeWithText(tomanFigure).assertIsDisplayed()

        // A MANUAL row has no business under «اسکن», and its absence there is what shows the chip
        // drives the query rather than restyling it.
        clickChip(CHIP_SCAN)
        rule.waitUntilDoesNotExist(hasText(tomanFigure), TIMEOUT_MS)

        clickChip(CHIP_ALL)
        ensureVisible(hasText(tomanFigure))
        rule.onNodeWithText(tomanFigure).assertIsDisplayed()
    }

    // ---- flow helpers ----------------------------------------------------------------------

    /** Types an amount and a note, then presses the converter's save button. */
    private fun saveConversion(rial: Long, note: String) {
        rule.onNodeWithText(AMOUNT_FIELD_LABEL).performTextInput(rial.toString())
        // The card figure, not the Rial line: the converter card (GlassComponents.kt:371) and the
        // invoice base row (AdvancedInvoiceCard.kt:302 via rialText) print the same Rial string, while
        // the half-Toman figure below the card's own unit word is unique on this screen.
        rule.waitUntilExactlyOneExists(hasText(tomanFigureOf(rial)), TIMEOUT_MS)
        rule.onNodeWithText(NOTE_FIELD_LABEL).performTextInput(note)
        clickConverterSaveButton()
    }

    private fun openHistoryTab() {
        val tab = hasText(TAB_HISTORY, substring = false) and hasClickAction()
        ensureVisible(tab)
        rule.onNode(tab).performClick()
        rule.waitForIdle()
    }

    private fun clickChip(label: String) {
        // `hasClickAction()` matters here: the row badges print the very same words «دستی» and «اسکن»
        // (HistoryScreen.kt:448 and :450) but are plain text, so without it both the chip and a badge match.
        val matcher = hasText(label, substring = false) and hasClickAction()
        ensureVisible(matcher)
        rule.onNode(matcher).performClick()
        rule.waitForIdle()
    }

    /**
     * Swipes until a save button is on screen, then clicks the first match in semantics traversal
     * order. Traversal follows the Column's layout order and the invoice card that repeats this label
     * (AdvancedInvoiceCard.kt:451) is mounted *below* the converter's button
     * (ManualInputScreen.kt:501/528), so the earliest match on screen is the one that files a plain
     * conversion, not an invoice.
     */
    private fun clickConverterSaveButton() {
        ensureVisible(hasText(SAVE_BUTTON))
        rule.onAllNodesWithText(SAVE_BUTTON)[0].performClick()
        rule.waitForIdle()
    }

    /**
     * Deletes only the rows this suite wrote, found by the notes they carry. A blanket
     * `DELETE FROM history_items` would make the suite re-runnable by throwing away the owner's real
     * financial history — the one loss this app may not cause, and the reason
     * `fallbackToDestructiveMigration` was removed from the app itself (AppDatabase.kt:85).
     */
    private fun deleteProbeRows() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = target.getDatabasePath(DB_NAME)
        if (!file.exists()) return
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.execSQL(
                "DELETE FROM $HISTORY_TABLE WHERE $NOTES_COLUMN IN (?, ?)",
                arrayOf<String>(NOTE_PROBE, NOTE_FILTER),
            )
        } finally {
            db.close()
        }
    }

    // ---- figure expectations ---------------------------------------------------------------

    /** What the row prints for a Rial amount: whole Toman, Persian decimal point, sub-Toman residue. */
    private fun tomanFigureOf(rial: Long): String =
        persianGrouped(rial / 10L) + '\u066B' + persianGrouped(rial % 10L)

    private fun rialLineOf(rial: Long): String = persianGrouped(rial) + RIAL_UNIT_SUFFIX

    /** The header the history screen shows when exactly one row survives the filters. */
    private fun countOfOneRow(): String = persianGrouped(1L) + COUNT_SUFFIX

    private fun persianGrouped(value: Long): String = buildString {
        grouped(value).forEach { c -> append(if (c in '0'..'9') '۰' + (c - '0') else c) }
    }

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

    // ---- visibility helper -----------------------------------------------------------------

    /**
     * The manual screen is one long `verticalScroll` Column and the history rows sit under a fold of
     * their own, so a node can exist in semantics while off screen — and `performClick()` is
     * hit-tested at the node's real coordinates. Swiped into view, bounded so a broken layout fails
     * the test instead of spinning.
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
