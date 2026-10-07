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

        /**
         * B-34. `3_400_012_000` carries the register's two figures, «12000» and «34000», each on its
         * own, and does NOT carry the ten-digit string the old rule welded out of them — so a query
         * naming both figures separates the two rules and nothing else.
         */
        const val FIRST_FIGURE = 12_000L
        const val SECOND_FIGURE = 34_000L
        const val WELD_RIAL = 3_400_012_000L
        const val WELD_TOMAN = 340_001_200L

        /**
         * The unit words, built from codepoints: this repository has had Write and Edit drop
         * characters out of Persian figures, so no Persian here is typed.
         */
        const val TOMAN_UNIT_FA = "\u062A\u0648\u0645\u0627\u0646"
        const val RIAL_UNIT_FA = "\u0631\u06CC\u0627\u0644"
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

    /** No words and no note at all, so only an amount can satisfy a part of a query against it. */
    private val weldRow = HistoryItemEntity(
        id = 9L,
        rawAmount = WELD_RIAL.toString(),
        rialAmount = WELD_RIAL,
        tomanAmount = WELD_TOMAN,
        tomanWords = "",
        timestamp = 0L,
        type = HistoryItemEntity.TYPE_MANUAL,
        notes = null,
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

    /**
     * B-34 case 1, measured: the old rule took the digits out of the WHOLE query and asked one amount
     * to hold them, so the query naming 12000 and 34000 asked for the ten-digit weld of the two and
     * `3_400_012_000` — which holds each of them on its own — answered nothing.
     */
    @Test
    fun twoFiguresNamedByOneQueryAreEachSatisfiedOnTheirOwn() {
        val persian = "${persianAmount(FIRST_FIGURE)} ${persianAmount(SECOND_FIGURE)}"
        val latin = "$FIRST_FIGURE $SECOND_FIGURE"
        assertTrue("naming $FIRST_FIGURE and $SECOND_FIGURE found nothing", historyRowMatches(weldRow, persian, null))
        assertTrue(historyRowMatches(weldRow, latin, null))
        assertFalse(
            "one satisfied figure was letting the row through on its own",
            historyRowMatches(weldRow, "$FIRST_FIGURE ${SECOND_FIGURE + 1_000L}", null),
        )
    }

    /**
     * B-34 case 2, the shape a user actually types: the two figures the card prints with the unit
     * word between them. The unit is a part the row's own words hold, and it must not be paid for by
     * welding the two figures around it.
     */
    @Test
    fun theTwoFiguresOfOneCardWithItsUnitWordBetweenThemFindThatCard() {
        val query = "${persianAmount(TOMAN)} $TOMAN_UNIT_FA ${persianAmount(RIAL)}"
        assertTrue("figure, unit, figure found nothing", historyRowMatches(row, query, null))
    }

    /** The register's acceptance sentence: the amount of one receipt typed with its unit. */
    @Test
    fun aFigureTypedWithItsUnitWordFindsTheRowWhoseWordsCarryThatUnit() {
        assertTrue(historyRowMatches(row, "${persianAmount(TOMAN)} $TOMAN_UNIT_FA", null))
        assertTrue(historyRowMatches(row, "1485000 $TOMAN_UNIT_FA", null))
    }

    /**
     * A unit word no part of the row carries is still not a match. Deliberately left that way: the
     * rule below only stops parts from welding, it does not let an unsatisfied word through.
     */
    @Test
    fun aUnitWordTheRowDoesNotCarryStillFindsNothing() {
        assertFalse(historyRowMatches(row, "${persianAmount(TOMAN)} $RIAL_UNIT_FA", null))
    }

    @Test
    fun aSingleFigureStillFindsItsRowAfterTheSplit() {
        assertTrue(historyRowMatches(weldRow, persianAmount(SECOND_FIGURE), null))
        assertTrue(historyRowMatches(weldRow, "$FIRST_FIGURE", null))
    }

    /** Words and a figure in one query, asking a row that holds every part of it. */
    @Test
    fun aFigureAndTheWordsOfTheSameRowMatchThatOneRow() {
        val query = "${persianAmount(TOMAN)} $TOMAN_UNIT_FA $NOTES_FA"
        assertTrue("figure plus the row's own words found nothing", historyRowMatches(row, query, null))
        assertFalse(historyRowMatches(row, "$query $RIAL_UNIT_FA", null))
    }

    @Test
    fun twoFiguresStillRespectTheTypeChip() {
        val query = "${persianAmount(FIRST_FIGURE)} ${persianAmount(SECOND_FIGURE)}"
        assertTrue(historyRowMatches(weldRow, query, HistoryItemEntity.TYPE_MANUAL))
        assertFalse(historyRowMatches(weldRow, query, HistoryItemEntity.TYPE_SCAN))
    }
}
