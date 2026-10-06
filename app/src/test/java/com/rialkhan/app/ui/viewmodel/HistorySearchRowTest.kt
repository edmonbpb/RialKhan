package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.ui.components.persianAmount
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
 */
class HistorySearchRowTest {

    private companion object {
        const val TOMAN = 1_485_000L
        const val RIAL = 14_850_000L
        const val NOTES_FA = "خرید هفتگی"
        const val WORDS_FA = "یک میلیون و چهارصد و هشتاد و پنج هزار تومان تمام"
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
}
