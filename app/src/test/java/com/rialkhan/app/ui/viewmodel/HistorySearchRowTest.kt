package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.ui.components.persianAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-17 — the history search box against a row, away from the screen.
 *
 * The figure a user copies off a card carries the grouping mark of B-16, and a stored amount carries
 * none, so the paste used to find nothing: the box translated the glyphs but compared the number
 * verbatim. These tests pin the copy-then-search round trip and the two things that must not break
 * while it works — matching by words and by note, and the type chip.
 *
 * The parts of a query are satisfied together, never one of them alone. A query that carries both a
 * figure and words is answered only by a row whose amounts hold those digits *and* whose own words or
 * note hold every one of those words, because in a money app the alternative is a wrong amount served
 * up as a result of the user's own search.
 */
class HistorySearchRowTest {

    private companion object {
        const val TOMAN = 1_485_000L
        const val RIAL = 14_850_000L
        const val NOTES_FA = "خرید هفتگی"
        const val WORDS_FA = "یک میلیون و چهارصد و هشتاد و پنج هزار تومان تمام"

        /**
         * The Latin note code and the Rial figure `HistoryPersistenceTest` writes on the phone to
         * isolate its own row from the owner's data — the code carries a digit, so the way the query
         * splits letters around it decides whether that suite still finds its row.
         */
        const val NOTE_CODE = "b9probe"
        const val PROBE_RIAL = 987_654_321L
    }

    private val row = HistoryItemEntity(
        id = 7L,
        rawAmount = RIAL.toString(),
        rialAmount = RIAL,
        tomanAmount = TOMAN,
        tomanWords = WORDS_FA,
        timestamp = 0L,
        type = HistoryItemEntity.TYPE_MANUAL,
        notes = NOTES_FA,
    )

    private val probeRow = HistoryItemEntity(
        id = 8L,
        rawAmount = PROBE_RIAL.toString(),
        rialAmount = PROBE_RIAL,
        tomanAmount = PROBE_RIAL / 10L,
        tomanWords = "",
        timestamp = 0L,
        type = HistoryItemEntity.TYPE_MANUAL,
        notes = NOTE_CODE,
    )

    @Test
    fun aFigureCopiedOffTheCardFindsItsOwnRow() {
        val pasted = persianAmount(TOMAN)
        assertTrue("searching for $pasted found nothing", historyRowMatches(row, pasted, null))
    }

    @Test
    fun aLatinCommaPasteFindsTheSameRow() {
        assertTrue(historyRowMatches(row, "1,485,000", null))
    }

    @Test
    fun plainDigitsStillFindTheAmountTheyBelongTo() {
        assertTrue(historyRowMatches(row, "۱۴۸۵۰۰۰۰", null))
        assertTrue(historyRowMatches(row, "1485000", null))
    }

    @Test
    fun wordsAndNotesStillMatchAsTyped() {
        assertTrue(historyRowMatches(row, "چهارصد", null))
        assertTrue(historyRowMatches(row, "هفتگی", null))
        assertFalse(historyRowMatches(row, "کرایه", null))
    }

    @Test
    fun theTypeChipStillNarrowsTheListOut() {
        assertTrue(historyRowMatches(row, "1485000", HistoryItemEntity.TYPE_MANUAL))
        assertFalse(historyRowMatches(row, "1485000", HistoryItemEntity.TYPE_SCAN))
    }

    @Test
    fun aBlankQueryShowsEverythingTheChipAllows() {
        assertTrue(historyRowMatches(row, "   ", null))
        assertFalse(historyRowMatches(row, "", HistoryItemEntity.TYPE_SCAN))
    }

    @Test
    fun aFigureThatMatchesCannotCarryAWordThatDoesNot() {
        assertFalse(historyRowMatches(row, "۱۴۸۵۰۰۰۰ رفاه", null))
        assertFalse(historyRowMatches(row, "1485000 کرایه", null))
    }

    @Test
    fun aFigureThatDoesNotMatchCannotBeCarriedByAWordThatDoes() {
        assertFalse(historyRowMatches(row, "خرید ۹۹۹", null))
        assertFalse(historyRowMatches(row, "۹۹۹ هفتگی", null))
    }

    @Test
    fun aFigureAndAWordOfTheSameRowFindItTogether() {
        assertTrue(historyRowMatches(row, "۱۴۸۵۰۰۰۰ خرید", null))
        assertTrue(historyRowMatches(row, "1485000 هفتگی", null))
        assertTrue(historyRowMatches(row, "${persianAmount(TOMAN)} چهارصد", null))
    }

    @Test
    fun theWordsOfAQueryAreSatisfiedTogetherNotAsOnePhrase() {
        assertTrue(historyRowMatches(row, "هفتگی چهارصد", null))
        assertFalse(historyRowMatches(row, "هفتگی کرایه", null))
    }

    @Test
    fun aQueryOfNothingButMarksFindsNothing() {
        assertFalse(historyRowMatches(row, "٬", null))
        assertFalse(historyRowMatches(row, "…،", null))
    }

    @Test
    fun aLatinNoteCodeIsSplitAtItsDigitAndStillFindsItsOwnRow() {
        assertEquals(listOf("b", "probe"), historyQueryWords(NOTE_CODE))
        assertTrue(historyRowMatches(probeRow, NOTE_CODE, null))
        assertFalse(historyRowMatches(probeRow, "b9kahn", null))
        assertFalse(historyRowMatches(probeRow, NOTE_CODE, HistoryItemEntity.TYPE_SCAN))
    }
}
