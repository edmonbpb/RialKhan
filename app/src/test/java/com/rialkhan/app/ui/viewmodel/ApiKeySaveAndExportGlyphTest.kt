package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.persianAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-2 and B-3 — the two small decisions [MainViewModel] makes about what it writes down.
 *
 * B-2: the key field used to hand every keystroke to `UserApiKeyManager.saveKey`, so typing a key
 * out left all 39 prefixes in `SharedPreferences` and a user who stopped halfway kept an app holding
 * a key that cannot work. [apiKeyStoreDecision] is the rule that replaced it, and it is Android-free
 * on purpose so the register's acceptance criterion — gradual typing stores nothing until the last
 * character — can be asserted without a device, a ViewModel or Robolectric.
 *
 * B-3: the exported history row printed money figures with `Long.toString()`, the one number in this
 * app a user reads in Latin digits while every card on screen reads Persian ones.
 * [historyExportRowFa] is that row, pure, so the column-by-column decision is pinned: money figures
 * change glyph, machine-readable columns do not.
 */
class ApiKeySaveAndExportGlyphTest {

    // Synthetic, shape-only vectors — the same ones `GeminiKeyFormatTest` uses, and never a real key.
    private val classicKey = "AIza" + "a".repeat(35)

    private val modernKey = "AQ." + "a".repeat(40)

    // ================================================================
    // B-2 — typing a key must not store it a character at a time.
    // ================================================================
    @Test
    fun everyProperPrefixOfAKeyIsRefusedByTheStore() {
        // 38 keystrokes of a 39-character key: the store is asked to write on none of them.
        val decisions = decisionsWhileTyping(classicKey.dropLast(1))

        assertTrue(
            "a half-typed key must never reach the store, got $decisions",
            decisions.all { it == ApiKeyStoreDecision.KEEP_STORED },
        )
    }

    @Test
    fun typingTheKeyOutLandsExactlyOneWrite() {
        val decisions = decisionsWhileTyping(classicKey)

        assertEquals(
            "38 prefixes write nothing, the 39th character writes the key",
            listOf(ApiKeyStoreDecision.STORE),
            decisions.filter { it != ApiKeyStoreDecision.KEEP_STORED },
        )
    }

    @Test
    fun bothAcceptedKeyShapesAreStored() {
        assertEquals(ApiKeyStoreDecision.STORE, apiKeyStoreDecision(classicKey))
        assertEquals(ApiKeyStoreDecision.STORE, apiKeyStoreDecision(modernKey))
    }

    @Test
    fun aPartialModernKeyIsNotStoredEither() {
        // One character short of the shortest accepted new-style key (40 characters).
        assertEquals(ApiKeyStoreDecision.KEEP_STORED, apiKeyStoreDecision("AQ." + "a".repeat(36)))
    }

    // ================================================================
    // B-2 — the honest answer to an edit that is complete but no longer a key.
    // ================================================================
    @Test
    fun aCompleteButMalformedEditKeepsTheStoredKey() {
        // 39 characters, right shape except for a character the alphabet rejects: it looks finished,
        // so storing it would replace a working key with junk. Leaving the store alone is the choice.
        val brokenAtLength = "AIza" + "a".repeat(34) + "!"

        assertEquals(39, brokenAtLength.length)
        assertEquals(ApiKeyStoreDecision.KEEP_STORED, apiKeyStoreDecision(brokenAtLength))
    }

    @Test
    fun pasteJunkNeverReplacesAStoredKey() {
        val junk = listOf("MY_GEMINI_API_KEY", "not-a-key", classicKey + "x", "AQ" + "a".repeat(41))

        junk.forEach { rejected ->
            val decision = apiKeyStoreDecision(rejected)
            assertEquals("must not be written: $rejected", ApiKeyStoreDecision.KEEP_STORED, decision)
        }
    }

    @Test
    fun aBlankedFieldClearsTheStoreRatherThanKeepingAnOldKey() {
        // Blank is not a keystroke in progress, it is the user saying «no key», so unlike a rejected
        // edit it does have to reach the store.
        assertEquals(ApiKeyStoreDecision.CLEAR, apiKeyStoreDecision(""))
        assertEquals(ApiKeyStoreDecision.CLEAR, apiKeyStoreDecision("   "))
    }

    // ================================================================
    // B-3 — the money columns of an exported row.
    // ================================================================
    @Test
    fun theMoneyColumnsArePersianAndGrouped() {
        val columns = exportColumns(rialAmount = 1_250_000L, tomanAmount = 125_000L)

        assertEquals("۱٬۲۵۰٬۰۰۰", columns[MONEY_RIAL])
        assertEquals("۱۲۵٬۰۰۰", columns[MONEY_TOMAN])
        assertEquals("۰", columns[MONEY_RESIDUE])
        for (index in MONEY_COLUMNS) {
            // no Latin digit anywhere, and at least one Persian digit: the glyph did move.
            val figure = columns[index]
            assertTrue("column $index: $figure", figure.all { it !in '0'..'9' })
            assertTrue("column $index: $figure", figure.any { it in '\u06F0'..'\u06F9' })
        }
    }

    @Test
    fun theExportGroupingIsTheEngineOwnGrouping() {
        // Only the glyphs and the grouping *mark* may differ from what `PersianNumberUtil` produces
        // (B-16); a second formatting rule in the ViewModel is the thing this defect must not replace
        // the old one with, so the digits and the positions of the separators are compared here.
        val columns = exportColumns(rialAmount = 12_345_678L, tomanAmount = 1_234_567L)

        assertEquals(
            PersianNumberUtil.formatWithCommas(12_345_678L),
            engineGroupingOf(columns[MONEY_RIAL]),
        )
        assertEquals(
            PersianNumberUtil.formatWithCommas(1_234_567L),
            engineGroupingOf(columns[MONEY_TOMAN]),
        )
    }

    /** Back to the machine string the engine writes: Persian glyphs and the Persian mark undone. */
    private fun engineGroupingOf(shown: String): String =
        PersianNumberUtil.toEnglishDigits(shown).replace('٬', ',')

    @Test
    fun aFiveRialResidueIsStillShownAndNeverVanishesInARowOfZeros() {
        val columns = exportColumns(rialAmount = 15L, tomanAmount = 1L)

        assertEquals("۱۵", columns[MONEY_RIAL])
        assertEquals("۱", columns[MONEY_TOMAN])
        assertEquals("۵", columns[MONEY_RESIDUE])
    }

    @Test
    fun theMachineReadableColumnsKeepTheirLatinCharacters() {
        val columns = exportColumns(rialAmount = 5_000L, tomanAmount = 500L)

        assertEquals(7, columns.size)
        assertEquals(TIMESTAMP, columns[0])
        // the timestamp is looked up by a spreadsheet, not read as an amount
        assertFalse(columns[0].any { it.code in 0x06F0..0x06F9 })
        assertEquals(HistoryItemEntity.TYPE_MANUAL, columns[5])
        assertEquals(NOTES_FA, columns[6])
        assertEquals(TOMAN_WORDS_FA, columns[4])
    }

    @Test
    fun theMoneyHelperMatchesTheCards() {
        // The exported file and the card are the *same* helper now, so this is the drift check the
        // comment promised: what `UiKit.persianAmount` prints is what the row carries.
        assertEquals(persianAmount(98_765L), persianMoneyFa(98_765L))
        assertEquals("۹۸" + '٬' + "۷۶۵", persianMoneyFa(98_765L))
    }

    /** The store's answer to every keystroke of typing [wholeKey] out one character at a time. */
    private fun decisionsWhileTyping(wholeKey: String): List<ApiKeyStoreDecision> =
        (1..wholeKey.length).map { apiKeyStoreDecision(wholeKey.substring(0, it)) }

    /** One exported row, cut into its columns. */
    private fun exportColumns(rialAmount: Long, tomanAmount: Long): List<String> =
        historyExportRowFa(TIMESTAMP, manualRow(rialAmount = rialAmount, tomanAmount = tomanAmount))
            .split('\t')

    private fun manualRow(rialAmount: Long, tomanAmount: Long) = HistoryItemEntity(
        id = 7L,
        rawAmount = rialAmount.toString(),
        rialAmount = rialAmount,
        tomanAmount = tomanAmount,
        tomanWords = TOMAN_WORDS_FA,
        timestamp = 0L,
        type = HistoryItemEntity.TYPE_MANUAL,
        notes = NOTES_FA,
    )

    private companion object {
        private const val TIMESTAMP = "2026/10/05 09:14"
        private const val NOTES_FA = "خرید"

        // opaque payload: the export passes the words column through, it never reformats it
        private const val TOMAN_WORDS_FA = "پانصد تومان تمام"
        private const val MONEY_RIAL = 1
        private const val MONEY_TOMAN = 2
        private const val MONEY_RESIDUE = 3
        private val MONEY_COLUMNS = listOf(MONEY_RIAL, MONEY_TOMAN, MONEY_RESIDUE)
    }
}
