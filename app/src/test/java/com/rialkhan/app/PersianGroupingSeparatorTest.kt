package com.rialkhan.app

import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.BentoQuickAmount
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDecimalDigits
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.components.rialText
import com.rialkhan.app.ui.viewmodel.persianMoneyFa
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-16 — the thousands mark of a number the user reads is the Persian one.
 *
 * `formatWithCommas` groups with an ASCII comma, and until this round the display path mapped only
 * the digits, so the history row printed «۱,۴۸۵,۰۰۰»: Persian digits around a Latin separator, which
 * T-27 already called a separator error on the one figure this app may not get wrong. These tests pin
 * the mark on the two screens' helpers and on the exported file, and pin the paste round trip — a
 * figure copied off the screen has to come back as the same amount, not as a truncated one.
 *
 * B-19 — the rule has one body ([PersianNumberUtil.toPersianAmount]) and three names for it: the
 * view's `persianAmount`, the export row's `persianMoneyFa`, and the engine's own. The cases below
 * therefore assert against **what a display site produces**, not only against the helpers: four
 * copies of one recipe agreed with each other right up until the register called that drift, and a
 * helper-only test stays green while a screen re-invents it.
 */
class PersianGroupingSeparatorTest {

    @Test
    fun screenFigureGroupsInThePersianMark() {
        assertEquals("۱٬۴۸۵٬۰۰۰", persianAmount(1_485_000L))
        assertEquals("۹۸٬۷۶۵٬۴۳۲٫۱", persianDecimalDigits(PersianNumberUtil.convertRialToToman(987_654_321L).formattedToman))
    }

    @Test
    fun noLatinCommaSurvivesInAShownFigure() {
        assertFalse(persianAmount(1_485_000L).contains(','))
        assertFalse(persianMoneyFa(1_485_000L).contains(','))
    }

    @Test
    fun exportedRowUsesTheSameMarkAsTheCard() {
        assertEquals("۱٬۴۸۵٬۰۰۰", persianMoneyFa(1_485_000L))
    }

    @Test
    fun aFigureCopiedOffTheScreenPastesBackToTheSameAmount() {
        val shown = persianAmount(14_850_000L)
        assertEquals(14_850_000L, PersianNumberUtil.parseAmount(shown))
        assertEquals(
            987_654_321L,
            PersianNumberUtil.parseAmount(
                persianDecimalDigits(PersianNumberUtil.convertRialToToman(987_654_321L).formattedToman),
            ),
        )
    }

    /** The machine string stays a machine string: the engine is not asked to speak Persian. */
    @Test
    fun engineStringsKeepTheAsciiGrouping() {
        assertEquals("1,485,000", PersianNumberUtil.formatWithCommas(1_485_000L))
        assertEquals("14,850,000", PersianNumberUtil.convertRialToToman(14_850_000L).formattedRial)
        assertEquals("1,485,000", PersianNumberUtil.convertRialToToman(14_850_000L).formattedToman)
    }

    // ================================================================
    // B-19 — the call sites, not only the helpers.
    // ================================================================

    /**
     * The invoice caption is the funnel with the unit word after it, byte for byte. The card used to
     * build this string out of three engine calls of its own — same output today, which is exactly why
     * the copy is worth pinning: a rule restated four times is one edit away from four answers.
     */
    @Test
    fun theInvoiceCaptionIsTheFunnelWithTheUnitWordAfterIt() {
        assertEquals("${persianAmount(1_485_000L)} ریال", rialText(1_485_000L))
        assertEquals("${persianAmount(1_000L)} ریال", rialText(1_000L))
        assertEquals("۱٬۴۸۵٬۰۰۰ ریال", rialText(1_485_000L))
    }

    /** The bento tile prints the same money the converter would: same figure, same string. */
    @Test
    fun theBentoTileCaptionIsTheFunnelWithTheUnitWordAfterIt() {
        // The tile stores Rial as toman × 10; 148_500 toman is the figure the register measured.
        val tile = BentoQuickAmount(labelFa = "", tomanAmount = 148_500L)

        assertEquals("${persianAmount(1_485_000L)} ریال", tile.rialCaption)
        assertEquals("۱٬۴۸۵٬۰۰۰ ریال", tile.rialCaption)
    }

    /**
     * One rule, three names. A display site that copies the recipe tends to copy it *almost* right —
     * the residue row of `Long.MAX_VALUE` and the zero row are where an approximation shows.
     */
    @Test
    fun everyNameForTheRuleAgreesOnEveryFigure() {
        listOf(0L, 5L, 999L, 1_000L, 1_485_000L, 14_850_000L, 987_654_321L, Long.MAX_VALUE).forEach {
            val rule = PersianNumberUtil.toPersianAmount(it)
            assertEquals("the view name diverged for $it", rule, persianAmount(it))
            assertEquals("the export row diverged for $it", rule, persianMoneyFa(it))
        }
    }

    /**
     * The OCR chip prints this rule, applied to the value the parser read — not the paper's string.
     *
     * `ScanScreen.kt:949` (was `:943`, then `:947`) builds the chip from `candidate.amount`, a `Long`.
     * It used to print `candidate.formattedText`, which is the receipt's own grouped span handed over
     * verbatim (`ReceiptOcrProcessor.kt:335,345,368`), so the mark arrived from outside the app and no
     * display-side mapping could vouch for it — that is B-22, pinned by
     * [theOcrChipIsOneStringForEveryPaperSeparatorStyle]. The site is inline in a composable and cannot
     * be rendered from a JVM test without Android, so this pins the string it now produces for the
     * measured figure, proves a comma-grouped paper still displays exactly what it displayed before, and
     * [noDisplaySourceRestatesTheGroupingRule] is what keeps the site off the funnel.
     */
    @Test
    fun theOcrChipPrintsThePaperFigureThroughTheFunnel() {
        val candidate = OcrCandidate(amount = 1_485_000L, formattedText = "1,485,000", confidence = 90)
        val chip = PersianNumberUtil.toPersianAmount(candidate.amount)

        assertEquals("a comma-grouped receipt must display what it displayed before",
            persianDigits(candidate.formattedText), chip)
        assertEquals("۱٬۴۸۵٬۰۰۰", chip)
        assertFalse(chip.contains(','))
        assertEquals(1_485_000L, PersianNumberUtil.parseAmount(chip))
    }

    /**
     * B-22 — the separator style is the paper's choice, so it may not reach a money figure.
     *
     * `FORMATTED_AMOUNT_REGEX` (`ReceiptOcrProcessor.kt:46`) admits U+002C, U+060C and a space between
     * the groups, while `toPersianGrouping` (`PersianNumberUtil.kt:121`) maps U+002C alone: printing the
     * paper's string through the funnel left «۲،۵۰۰،۰۰۰» and «۲ ۵۰۰ ۰۰۰» on screen with a mark the app
     * never chose, and only the ASCII style was pinned. Printing `candidate.amount` removes the paper
     * from the picture — one amount in, one string out, for all three styles.
     */
    @Test
    fun theOcrChipIsOneStringForEveryPaperSeparatorStyle() {
        // The three separators as code points, so a bidi-aware editor cannot mis-set a fixture.
        val paperStyles = listOf(',', '\u060C', ' ').map { mark -> "2${mark}500${mark}000" }

        // `ReceiptOcrProcessor.kt:336-341` strips exactly these three marks and reads the digits, so all
        // three papers really are the same amount, and only the same amount, reaches the candidate.
        paperStyles.forEach { paper -> assertEquals(2_500_000L, PersianNumberUtil.parseAmount(paper)) }

        val chips = paperStyles.map { paper ->
            val candidate = OcrCandidate(amount = 2_500_000L, formattedText = paper, confidence = 90)
            PersianNumberUtil.toPersianAmount(candidate.amount)
        }

        assertEquals("the chip depends on the paper's separator style -> $paperStyles",
            setOf("۲٬۵۰۰٬۰۰۰"), chips.toSet())

        chips.forEach { chip ->
            assertFalse("U+002C survived onto the chip -> $chip", chip.contains(','))
            assertFalse("U+060C survived onto the chip -> $chip", chip.contains('\u060C'))
            assertFalse("a space sits inside the figure -> $chip", chip.contains(' '))
            assertEquals(2_500_000L, PersianNumberUtil.parseAmount(chip))
        }
    }

    /**
     * A re-inline stays byte-identical, so no assertion on values can catch it — that is exactly how
     * B-16 closed with four copies of the rule still in the tree. This reads the display sources
     * themselves: outside the funnel, the view layer may not name the engine's grouping primitives at
     * all, because the only reason to name them is to rebuild a rule that already has a name.
     */
    @Test
    fun noDisplaySourceRestatesTheGroupingRule() {
        val root = displaySources()
        val readNames = mutableSetOf<String>()
        val offenders = mutableListOf<String>()

        root.walkTopDown().forEach { file ->
            if (!file.isFile || file.extension != "kt") return@forEach
            readNames += file.name
            if (file.name == FUNNEL_FILE) return@forEach
            val code = codeOnly(file.readText())
            val hits = RECIPE_CALLS.filter { code.contains(it) }
            if (hits.isNotEmpty()) offenders += "${file.name}: $hits"
        }

        PINNED_SOURCES.forEach { assertTrue("the scan never read $it under $root", it in readNames) }
        assertTrue("a display site re-inlines the grouping rule -> $offenders", offenders.isEmpty())
    }

    private companion object {
        /** The funnel is the one view-layer file allowed to name the primitives. */
        const val FUNNEL_FILE = "UiKit.kt"

        /** The two halves of the recipe: the ASCII grouping and the Persian mark. */
        val RECIPE_CALLS = listOf("toPersianGrouping(", "formatWithCommas(")

        /** The sites B-16 named and B-19 closed — a scan that read none of them proves nothing. */
        val PINNED_SOURCES = listOf(
            FUNNEL_FILE,
            "AdvancedInvoiceCard.kt",
            "BentoGridDashboard.kt",
            "MainViewModel.kt",
            "ScanScreen.kt",
        )

        val BLOCK_COMMENT = Regex("/\\*[\\s\\S]*?\\*/")
        val LINE_COMMENT = Regex("//[^\\n\\r]*")

        /** The display layer is a source tree, so the test reads it from the module — never a device. */
        fun displaySources(): File {
            val fromModule = File("src/main/java/com/rialkhan/app/ui")
            val fromRoot = File("app/src/main/java/com/rialkhan/app/ui")
            return when {
                fromModule.isDirectory -> fromModule
                fromRoot.isDirectory -> fromRoot
                else -> throw IllegalStateException(
                    "no display sources under ${System.getProperty("user.dir")} — this test would " +
                        "otherwise pass by reading nothing",
                )
            }
        }

        /**
         * A quote of the old recipe is not a call of it: `GlassComponents.kt:253` and
         * `HistoryScreen.kt:448` keep the dead wording in comments, so the scan reads code only.
         */
        fun codeOnly(text: String): String =
            text.replace(BLOCK_COMMENT, "").replace(LINE_COMMENT, "")
    }
}
