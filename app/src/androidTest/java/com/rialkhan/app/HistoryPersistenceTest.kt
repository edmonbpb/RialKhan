package com.rialkhan.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rialkhan.app.domain.engine.PersianNumberUtil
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
 * (`ManualInputScreen.kt`, the field labelled «یادداشت (اختیاری)», its own `label`), so the «یادداشت: …» line is asserted rather than left as a TODO: the
 * note is written by `saveCurrentConversionToHistory` through `historyNoteOrNull`
 * (MainViewModel.kt) and printed from the row's `notes` in HistoryScreen.kt.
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
        /** ManualInputScreen.kt — the `text` that says the manual converter is on screen. */
        const val SCREEN_HINT = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید"

        /** The amount field's `label`: `ManualInputScreen.kt` (the field labelled «تایپ یا چسباندن مبلغ»). */
        const val AMOUNT_FIELD_LABEL = "تایپ یا چسباندن مبلغ"

        /** ManualInputScreen.kt — the note field's `label`, which becomes the row's `notes`. */
        const val NOTE_FIELD_LABEL = "یادداشت (اختیاری)"

        /**
         * The converter's own save control. A second button used to carry this identical label --
         * the pre-invoice card's -- so `clickConverterSaveButton` had to choose by geometry.
         * The card is gone, so the label is unique on the screen; the geometry pick stays because the
         * note field is a more stable anchor than a traversal order.
         */
        private const val SAVE_BUTTON = "ذخیره در تاریخچه"

        /** AppScreen.kt:26 — the history tab in the bottom bar. */
        const val TAB_HISTORY = "تاریخچه"

        /** HistoryScreen.kt — the prefix the row prints in front of its stored `notes`. */
        const val NOTE_PREFIX = "یادداشت: "

        /**
         * HistoryScreen.kt — the unit printed after the row's `formattedRialFa`. Copied with its
         * leading space, which is how the production template `"$formattedRialFa ریال"` spells it.
         */
        const val RIAL_UNIT_SUFFIX = " ریال"

        /**
         * HistoryScreen.kt — the header count of the *filtered* `historyList`, for one row. The
         * digit is the engine's own `toPersianDigits(size)`, so it is built here rather than pasted.
         */
        const val COUNT_SUFFIX = " مورد ذخیره شده"

        /** HistoryScreen.kt — the content description of a row's own delete button. */
        const val DELETE_ROW_ACTION = "حذف این مورد"

        /** T-40 — the row's own confirmation, its two answers. */
        const val DELETE_DIALOG_TITLE = "حذف این تراکنش؟"
        const val DELETE_CONFIRM = "بله، حذف کن"
        const val DELETE_CANCEL = "انصراف"

        /** HistoryScreen.kt's `contentDescription` — the button that clears the search field. */
        const val CLEAR_SEARCH_ACTION = "پاک کردن جستجو"

        /**
         * B-52 — the three labels the history header is about, every one of them written as escapes so
         * these lines stay pure ASCII: a needle that no writing tool can re-spell is the only kind that
         * can be trusted to still mean the same phrase tomorrow. The first is the string the removal
         * commit `b4bac38` deleted — read back out of that commit, not remembered — and the other two
         * are sliced out of the header this suite is standing in front of.
         *
         * The same commit also deleted a Toast carrying «متن تاریخچه در کلیپ‌بورد کپی شد». That string
         * is deliberately not asserted: a Toast is not a Compose node, so a count over this tree would
         * read zero whether the toast still existed or not, and a check that cannot notice the thing it
         * names is not a guard.
         */
        const val REMOVED_COPY_DESC = "\u062e\u0631\u0648\u062c\u06cc \u0645\u062a\u0646\u06cc \u0648" +
            " \u06a9\u067e\u06cc"
        const val SHARE_HISTORY_ACTION = "\u0627\u0634\u062a\u0631\u0627\u06a9\u200c\u06af\u0630\u0627\u0631\u06cc " +
            "\u0645\u062a\u0646 \u062a\u0627\u0631\u06cc\u062e\u0686\u0647"
        const val DELETE_ALL_ACTION = "\u067e\u0627\u06a9 \u06a9\u0631\u062f\u0646 \u0647\u0645\u0647 " +
            "\u062a\u0627\u0631\u06cc\u062e\u0686\u0647"

        /** HistoryScreen.kt — the `HistoryEmptyState` this screen reaches when nothing is left. */
        const val EMPTY_HISTORY = "تاریخچه خالی است"

        /** HistoryScreen.kt — the `HistoryEmptyState` heading while a search/type filter is active. */
        const val EMPTY_FILTERED_HISTORY =
            "\u0686\u06cc\u0632\u06cc \u067e\u06cc\u062f\u0627 \u0646\u0634\u062f"

        /** The type filter chips — the three `HistoryFilterChip` calls in `HistoryScreen`. */
        const val CHIP_ALL = "همه"

        const val CHIP_SCAN = "اسکن"
        const val CHIP_MANUAL = "دستی"

        /** The Room database file's own `DATABASE_NAME`, AppDatabase.kt:35. */
        const val DB_NAME = "rialkhan.db"

        /** The entity's Room `tableName`, HistoryItemEntity.kt:12. */
        const val HISTORY_TABLE = "history_items"

        /** The `notes` column as `@ColumnInfo` declares it, HistoryItemEntity.kt:44. */
        const val NOTES_COLUMN = "notes"

        const val TIMEOUT_MS = 10_000L
        const val MAX_SWIPES = 14

        /** Test data, never a production string: Latin-only so no RTL copy step can corrupt it. */
        const val NOTE_PROBE = "b9probe"
        const val NOTE_FILTER = "b9filter"

        /**
         * What the search box gets, which is no longer the note itself. Since register row B-35 a run
         * of digits in a query has to *be* one of the row's two amounts, so typing the «9» of
         * «b9probe» asks for a row worth nine and filters this probe's own row out. The letters still
         * isolate the row by its note; the digit-splitting that «b9probe» used to demonstrate on the
         * phone is pinned on the JVM instead (`HistorySearchRowTest`).
         */
        const val SEARCH_PROBE = "probe"
        const val SEARCH_FILTER = "filter"
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun launchIntoTheManualTab() {
        markAppLockSuggestionShown()
        // No door, no tap: the sign-in gate was removed on 2026-10-17
        // (docs/reports/raw/no-login-gate-contract-2026-10-17.md) and the app opens on
        // `AppScreen.MANUAL` (MainViewModel.kt) inside the Scaffold `MainActivity.kt:99-113` builds
        // unconditionally, which is the screen this class saves its probe row from.
        // `resetSignedInState()` stays, but for a different reason than the gate. This class really does
        // file rows (`SAVE_BUTTON`, then `deleteProbeRows()`), and while a session is on record the
        // automatic Drive lane (the tick `MainActivity.kt` collects, gated on
        // `signedIn = accessState.value.isLoggedIn` at MainViewModel.kt) has an account to push them
        // to. Ending the session first is what keeps a history test out of the owner's real Drive folder.
        // It leaves the handset holding no session, which is a fact about the run order, not a premise any
        // other class may assume — see `auth/DriveSendResultTest`, which now reads the stored state.
        resetSignedInState()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntilExactlyOneExists(hasText(SCREEN_HINT, substring = false), TIMEOUT_MS)
    }

    @After
    fun removeWhatThisRunWrote() {
        scenario.close()
        deleteProbeRows()
    }

    @Test
    fun savedConversionSurvivesReopenAndIsFilteredByItsNote() {
        val rial = 987_654_321L
        saveConversion(rial, NOTE_PROBE)
        openHistoryTab()

        // The row prints the Toman with its sub-Toman residue (HistoryScreen.kt; register row T-6),
        // the Rial it was stored as (HistoryScreen.kt), and the note (item.notes, HistoryScreen.kt).
        val tomanFigure = tomanFigureOf(rial)
        val rialLine = rialLineOf(rial)
        val noteLine = NOTE_PREFIX + NOTE_PROBE

        // Isolate this run's row before asserting anything on it: an identical amount already in the
        // owner's history makes every "exactly one node" check below ambiguous, which is what happened
        // on the SM-A155F when a hand-made row carried the same figure.
        rule.onNode(hasSetTextAction()).performTextInput(SEARCH_PROBE)
        rule.waitUntilExactlyOneExists(hasText(countOfOneRow()), TIMEOUT_MS)

        // The row prints the Toman with its sub-Toman residue (HistoryScreen's `formattedToman` line,
        // T-6), the Rial it was stored as, and the note.
        ensureVisible(hasText(tomanFigure))
        rule.onNodeWithText(tomanFigure).assertIsDisplayed()
        ensureVisible(hasText(rialLine))
        rule.onNodeWithText(rialLine).assertIsDisplayed()
        ensureVisible(hasText(noteLine))
        rule.onNodeWithText(noteLine).assertIsDisplayed()
        rule.onAllNodesWithText(noteLine).assertCountEquals(1)
        rule.onAllNodesWithText(tomanFigure).assertCountEquals(1)

        // With the filter down, this row's delete button is the only one on the screen.
        val deleteButton = hasContentDescription(DELETE_ROW_ACTION) and hasClickAction()
        ensureVisible(deleteButton)
        rule.onNode(deleteButton).performClick()

        // T-40 — the press opens a question, it is not the answer. Cancelling has to leave the row
        // where it was, otherwise the dialog is decoration and the tap still deletes.
        rule.waitUntilExactlyOneExists(hasText(DELETE_DIALOG_TITLE), TIMEOUT_MS)
        rule.onNodeWithText(DELETE_CANCEL).performClick()
        rule.waitUntilDoesNotExist(hasText(DELETE_DIALOG_TITLE), TIMEOUT_MS)
        rule.onAllNodesWithText(noteLine).assertCountEquals(1)
        assertTrue(
            "the row left history even though «$DELETE_CANCEL» was pressed",
            rowWithNoteExists(NOTE_PROBE),
        )

        rule.onNode(deleteButton).performClick()
        rule.waitUntilExactlyOneExists(hasText(DELETE_DIALOG_TITLE), TIMEOUT_MS)
        rule.onNodeWithText(DELETE_CONFIRM).performClick()
        rule.waitUntilDoesNotExist(hasText(noteLine), TIMEOUT_MS)

        // While the note search is still active, HistoryScreen shows the filtered empty state.
        rule.waitUntilExactlyOneExists(hasText(EMPTY_FILTERED_HISTORY), TIMEOUT_MS)
        rule.onNodeWithText(EMPTY_FILTERED_HISTORY).assertIsDisplayed()

        // Drop the filter: the figures have to be gone from the table, not merely hidden by the query,
        // and the unfiltered empty-history state must take over.
        val clearSearch = hasContentDescription(CLEAR_SEARCH_ACTION) and hasClickAction()
        rule.waitUntilExactlyOneExists(clearSearch, TIMEOUT_MS)
        rule.onNode(clearSearch).performClick()
        rule.waitUntilExactlyOneExists(hasText(EMPTY_HISTORY), TIMEOUT_MS)
        rule.onNodeWithText(EMPTY_HISTORY).assertIsDisplayed()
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
        rule.onNode(hasSetTextAction()).performTextInput(SEARCH_FILTER)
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

    /**
     * B-52 — the history header keeps the two controls it was asked to keep and carries no trace of the
     * one it was asked to drop.
     *
     * The register closed this on a reading of the source, and the ledger step retracted the claim that
     * a test guarded it because no such test had ever existed. So this case stands in front of the real
     * header with a row of its own in the list: the copy-to-clipboard description that commit `b4bac38`
     * deleted must match nothing, while the share control and the clear-all control must each match
     * exactly one clickable node. An absence asserted without a node that can be put back is a note, not
     * a guard, so each direction gets its own deliberate break in the run this file's witness records.
     *
     * The list is filtered to a note this run wrote, for the reason this suite already states above: the
     * owner's history is real data and an identical row elsewhere would decide the counts.
     */
    @Test
    fun historyHeaderKeepsShareAndClearAllAndHasNoCopyButton() {
        saveConversion(700_000_007L, NOTE_PROBE)
        openHistoryTab()
        rule.onNode(hasSetTextAction()).performTextInput(SEARCH_PROBE)
        rule.waitUntilExactlyOneExists(hasText(countOfOneRow()), TIMEOUT_MS)

        rule.onAllNodes(hasContentDescription(REMOVED_COPY_DESC)).assertCountEquals(0)

        val share = hasContentDescription(SHARE_HISTORY_ACTION) and hasClickAction()
        ensureVisible(share)
        rule.onAllNodes(share).assertCountEquals(1)

        val clearAll = hasContentDescription(DELETE_ALL_ACTION) and hasClickAction()
        ensureVisible(clearAll)
        rule.onAllNodes(clearAll).assertCountEquals(1)
    }

    // ---- flow helpers ----------------------------------------------------------------------

    /**
     * Types an amount and a note, presses the converter's save button, and waits for the row to exist
     * in the database.
     *
     * The witness is the row, not the screen. Measured on the SM-A155F, the press this suite used to
     * make filed nothing while every on-screen signal — the card, the grouped figure, the button label
     * — stayed indistinguishable from a save that worked, so only reading `history_items` says which
     * of the two happened. The keyboard is dismissed first because it covers the lower half of a
     * column this screen has to scroll anyway.
     */
    private fun saveConversion(rial: Long, note: String) {
        rule.onNodeWithText(AMOUNT_FIELD_LABEL).performTextInput(rial.toString())
        // B-67, measured 2026-10-13 on emulator-5554 — the manual screen's figure is the
        // `FloatingFinancialIsland`'s: it prints the WHOLE Toman through the engine's own grouping
        // (`FloatingFinancialIsland.kt:119` and `:137`, `persianAmount(counted)`) and puts the
        // sub-Toman residue on a line of its own at `:159`. The combined «toman.residue» string belongs
        // to `PersianAmountCard`, which B-50 took off this screen (`ManualInputScreen.kt`), so
        // waiting for it here is what made every case in this class time out on every device. The
        // expectation is now taken from `PersianNumberUtil.toPersianAmount` — the very function the
        // island calls — so it cannot drift from the screen the way the hand-copied shape did.
        rule.waitUntilExactlyOneExists(hasText(PersianNumberUtil.toPersianAmount(rial / 10L)), TIMEOUT_MS)
        rule.onNodeWithText(NOTE_FIELD_LABEL).performTextInput(note)
        Espresso.closeSoftKeyboard()
        clickConverterSaveButton()
        // The witness is the row, not a toast: a press that lands on nothing and a press that saved
        // look identical on screen, and "what was typed reaches history" is the half of B-9 that was
        // still unproven.
        var filed = false
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!filed && System.currentTimeMillis() < deadline) {
            filed = rowWithNoteExists(note)
            if (!filed) Thread.sleep(250L)
        }
        assertTrue(
            "nothing reached history for note $note — the save press found " +
                rule.onAllNodes(hasText(SAVE_BUTTON)).fetchSemanticsNodes().size.toString() +
                " nodes labelled «$SAVE_BUTTON» and none of them filed a row",
            filed,
        )
    }

    /** Reads this run's own row straight out of the file Room writes, with no UI in the way. */
    private fun rowWithNoteExists(note: String): Boolean {
        val file = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath(DB_NAME)
        if (!file.exists()) return false
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery(
                "SELECT 1 FROM $HISTORY_TABLE WHERE $NOTES_COLUMN = ? LIMIT 1",
                arrayOf(note),
            ).use { return it.moveToFirst() }
        } finally {
            db.close()
        }
    }

    private fun openHistoryTab() {
        val tab = hasText(TAB_HISTORY, substring = false) and hasClickAction()
        ensureVisible(tab)
        rule.onNode(tab).performClick()
        rule.waitForIdle()
    }

    private fun clickChip(label: String) {
        // `hasClickAction()` matters here: the row badges print the very same words «دستی» and «اسکن»
        // (the row badge's own `isScan` branch) but are plain text, so without it both the chip and a badge match.
        val matcher = hasText(label, substring = false) and hasClickAction()
        ensureVisible(matcher)
        rule.onNode(matcher).performClick()
        rule.waitForIdle()
    }

    /**
     * Presses the converter's own save button, chosen by geometry from the note field.
     *
     * There used to be two buttons with this label -- the converter's and the pre-invoice card's --
     * and semantics traversal order is not layout order: measured on the SM-A155F, pressing `[0]`
     * after scrolling produced two matches on screen and no row in the database, while the very same
     * amount and note saved on the first press by hand. The card is gone, so the ambiguity is, but the
     * note field is still a more stable anchor than a traversal order, so the pick stays.
     */
    private fun clickConverterSaveButton() {
        val noteLabel = hasText(NOTE_FIELD_LABEL, substring = false)
        val save = hasText(SAVE_BUTTON) and hasClickAction()
        ensureVisible(noteLabel)
        val viewportHeight = rule.viewportBounds().height
        var box: Rect? = null
        var steps = 0
        while (box == null && steps <= MAX_SWIPES) {
            val noteBottom = rule.onAllNodes(noteLabel).fetchSemanticsNodes()
                .firstOrNull()?.boundsInRoot?.bottom
                ?: break
            box = rule.onAllNodes(save).fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.top >= noteBottom && it.bottom <= viewportHeight }
                .minByOrNull { it.top }
            if (box == null) rule.scrollStep(forward = true)
            steps++
        }
        assertTrue(
            "no «$SAVE_BUTTON» button fully visible below the note field -- measured: " +
                "viewport height ${viewportHeight.toInt()}, note bottom " +
                (rule.onAllNodes(noteLabel).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.bottom
                    ?: -1f)?.toInt()
                .toString() + ", save nodes " +
                rule.onAllNodes(save).fetchSemanticsNodes().joinToString(" | ") { node ->
                    val b = node.boundsInRoot
                    "[${b.left.toInt()},${b.top.toInt()}][${b.right.toInt()},${b.bottom.toInt()}]"
                } + " (after $steps scroll steps)",
            box != null,
        )
        val target = box as Rect
        rule.onNode(SemanticsMatcher("«$SAVE_BUTTON» at $target") { it.boundsInRoot == target })
            .performClick()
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

    /** Persian digits and the Persian grouping mark, as the screen prints them since B-16. */
    private fun persianGrouped(value: Long): String = buildString {
        grouped(value).forEach { c -> append(if (c in '0'..'9') '۰' + (c - '0') else c) }
    }.replace(',', '٬')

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
        val viewport = rule.viewportBounds()
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b = node.boundsInRoot
            b.top >= 0f && b.bottom <= viewport.height && b.left >= 0f && b.right <= viewport.width
        }
    }
}
