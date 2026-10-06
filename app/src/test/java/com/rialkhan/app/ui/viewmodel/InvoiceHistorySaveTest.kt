package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.HistoryMapper
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.money.InvoiceMath
import com.rialkhan.app.ui.components.invoiceTotalsOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-16 — the two columns a save from the manual screen writes and never used to: `notes`, and the
 * invoice's `receiptType`.
 *
 * [historyNoteOrNull] is the note decision [MainViewModel.saveCurrentConversionToHistory] and
 * [MainViewModel.saveInvoiceTotalsToHistory] both run through, and
 * [com.rialkhan.app.data.mapper.HistoryMapper.fromInvoiceTotals] is the row the pre-invoice card's
 * save button produces. Both are Android-free, so this file pins them down without Robolectric.
 *
 * The invariant the money tests keep is the one the card's own KDoc promises: the figure on the
 * screen is the figure in the table. Nothing may recompute the invoice on the way down.
 */
class InvoiceHistorySaveTest {

    // ================================================================
    // The note field.
    // ================================================================
    @Test
    fun anEmptyNoteFieldWritesNoNote() {
        assertNull(historyNoteOrNull(null))
        assertNull(historyNoteOrNull(""))
        assertNull(historyNoteOrNull("   "))
    }

    @Test
    fun aNoteKeepsItsWordsAndLosesItsPadding() {
        assertEquals(NOTE_FA, historyNoteOrNull("  $NOTE_FA  "))
        assertEquals(NOTE_FA, historyNoteOrNull("\n$NOTE_FA\t"))
    }

    @Test
    fun aBlankFieldLeavesTheNotesColumnEmptyRatherThanEmptyString() {
        val totals = invoiceTotalsOrNull(baseRial = 50_000L, discountPercent = 0, applyVat = false)!!

        for (raw in listOf<String?>(null, "", "   ", "\t")) {
            assertNull(totals.toHistoryItemEntity(notes = historyNoteOrNull(raw)).notes)
        }
    }

    // ================================================================
    // The payable figure, which is the only thing the invoice row may carry.
    // ================================================================
    @Test
    fun theRowCarriesThePayableFigureAndNotTheBase() {
        // base 1,500,000 minus 10 % (150,000) is 1,350,000, plus 10 % VAT (135,000): payable
        // 1,485,000, which is the line the card prints and the only number that may be stored.
        val totals = invoiceTotalsOrNull(baseRial = 1_500_000L, discountPercent = 10, applyVat = true)!!
        assertEquals(1_485_000L, totals.finalRial)

        val row = totals.toHistoryItemEntity(notes = NOTE_FA)

        assertEquals(1_485_000L, row.rialAmount)
        assertNotEquals(
            "the stored figure is the payable line, never the typed base",
            totals.baseRial,
            row.rialAmount,
        )
        assertEquals(148_500L, row.tomanAmount)
        assertEquals(
            "the Toman columns are that same Rial read once, not a second invoice pass",
            PersianNumberUtil.convertRialToToman(totals.finalRial).tomanWords,
            row.tomanWords,
        )
        assertEquals(NOTE_FA, row.notes)
    }

    @Test
    fun everyBaseTheCardAcceptsStoresThePayableItPrinted() {
        for (base in listOf(10_000L, 12_500_000L, 999_999_999_999_999L)) {
            for (percent in listOf(0, 7, 15, 100)) {
                for (vat in listOf(false, true)) {
                    val totals = invoiceTotalsOrNull(
                        baseRial = base,
                        discountPercent = percent,
                        applyVat = vat,
                    )
                    assertTrue("the card must compute $base / $percent / $vat", totals != null)

                    val row = totals!!.toHistoryItemEntity()

                    assertEquals(totals.finalRial, row.rialAmount)
                    assertEquals(HistoryItemEntity.RECEIPT_TYPE_INVOICE, row.receiptType)
                    assertEquals(HistoryItemEntity.TYPE_MANUAL, row.type)
                    assertNull("a save with no note must not invent one", row.notes)
                }
            }
        }
    }

    @Test
    fun aPayableWithARialResidueKeepsTheHalfTomanWords() {
        // Five Rial holds no whole Toman; the row must not read as a bare zero the way T-6 found.
        val totals = invoiceTotalsOrNull(baseRial = 5L, discountPercent = 0, applyVat = false)!!

        val row = totals.toHistoryItemEntity()

        assertEquals(5L, row.rialAmount)
        assertEquals(0L, row.tomanAmount)
        assertEquals(HALF_TOMAN_PHRASE, row.tomanWords)
    }

    // ================================================================
    // The category the history list renders.
    // ================================================================
    @Test
    fun aSavedInvoiceIsFiledApartFromAScannedReceiptOfTheSameFigure() {
        val scanRow = HistoryMapper.fromOcrCandidate(
            OcrCandidate(
                amount = 1_485_000L,
                formattedText = "1,485,000",
                confidence = 90,
                label = LABEL_FA,
                currencyUnit = RIAL_WORD,
            ),
        )
        val invoiceRow = invoiceTotalsOrNull(
            baseRial = 1_500_000L,
            discountPercent = 10,
            applyVat = true,
        )!!.toHistoryItemEntity()

        assertEquals(HistoryItemEntity.RECEIPT_TYPE_RECEIPT, scanRow.receiptType)
        assertEquals(HistoryItemEntity.RECEIPT_TYPE_INVOICE, invoiceRow.receiptType)
        assertNotEquals("the badge is the distinction, and the money must not add another",
            scanRow.receiptType, invoiceRow.receiptType)
        assertEquals(scanRow.rialAmount, invoiceRow.rialAmount)
    }

    @Test
    fun aboveTheCeilingThereIsNoTotalsObjectToSave() {
        // The card builds its save button inside the block that needs a non-null result of this very
        // guard, so a null here is what keeps an uncomputable payable out of the history instead of a
        // clamped guess at it.
        assertNull(invoiceTotalsOrNull(InvoiceMath.MaxSupportedBaseRial + 1L, 0, false))
        assertNull(invoiceTotalsOrNull(Long.MAX_VALUE, 0, false))
    }

    private companion object {
        /** «خرید هفتگی» — an ordinary one-line note. */
        private const val NOTE_FA = "خرید هفتگی"

        private const val HALF_TOMAN_PHRASE = "نیم تومان (پنج ریال)"
        private const val LABEL_FA = "مبلغ قابل پرداخت"
        private const val RIAL_WORD = "ریال"
    }
}
