package com.rialkhan.app

import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionScanResult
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
 *
 * B-23 — the guard of that last paragraph saw less than it claimed, so it now reads **values** as well
 * as names: every display name a JVM test can reach is handed the same figures and must answer with
 * the funnel's own string, and the source scan that names the primitives reads the whole app module
 * rather than one folder of it.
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
        FIGURES.forEach {
            val rule = PersianNumberUtil.toPersianAmount(it)
            assertEquals("the view name diverged for $it", rule, persianAmount(it))
            assertEquals("the export row diverged for $it", rule, persianMoneyFa(it))
        }
    }

    /**
     * B-23 — the guard reads figures, not only names.
     *
     * A scan for names can be satisfied by a rename; what the register actually complains about is a
     * site that *answers a figure differently*. Each display name a JVM test can reach is therefore
     * handed the residue and boundary figures and must return [PersianNumberUtil.toPersianAmount]'s
     * own string for the same figure — no Latin `,`, no Arabic `،`, and every one of them has to paste
     * back to the figure it was given. A name that produced nothing is itself a failure: a producer
     * that quietly returns null would check nothing at all.
     */
    @Test
    fun everyReachableDisplayNameIsTheFunnelForEveryFigure() {
        val producers = listOf(
            "UiKit.persianAmount" to { figure: Long -> persianAmount(figure) },
            "MainViewModel.persianMoneyFa" to { figure: Long -> persianMoneyFa(figure) },
            "AdvancedInvoiceCard.rialText" to { figure: Long -> rialText(figure).removeSuffix(RIAL_UNIT) },
            // The tile holds Toman, so `toman × 10` is its figure: a Rial amount with a sub-Toman
            // residue has no tile, and `Long.MAX_VALUE` has none either because the × 10 overflows.
            "BentoQuickAmount.rialCaption" to { figure: Long ->
                if (figure % 10L != 0L) null
                else BentoQuickAmount(labelFa = "", tomanAmount = figure / 10L)
                    .rialCaption.removeSuffix(RIAL_UNIT)
            },
            // The chip expression itself — `ScanScreen.kt:949` — on the value the parser read.
            "ScanScreen.kt:949 chip" to { figure: Long ->
                PersianNumberUtil.toPersianAmount(
                    OcrCandidate(amount = figure, formattedText = "1,485,000", confidence = 90).amount,
                )
            },
        )

        val exercised = mutableMapOf<String, Int>()
        FIGURES.forEach { figure ->
            producers.forEach { (name, produce) ->
                val shown = produce(figure) ?: return@forEach
                exercised[name] = (exercised[name] ?: 0) + 1
                assertEquals("$name diverged from the funnel for $figure", PersianNumberUtil.toPersianAmount(figure), shown)
                assertFalse("$name printed a Latin grouping comma for $figure -> $shown", shown.contains(','))
                assertFalse("$name printed an Arabic grouping comma for $figure -> $shown", shown.contains('\u060C'))
                assertEquals("$name does not paste back to $figure -> $shown", figure, PersianNumberUtil.parseAmount(shown))
            }
        }

        producers.forEach { (name, _) ->
            assertTrue("$name never reached the funnel comparison it claims to pin", (exercised[name] ?: 0) > 0)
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
     * measured figure, proves a comma-grouped paper still displays exactly what it displayed before,
     * and [noDisplaySourceRestatesTheGroupingRule] is what keeps the site **on** the funnel: the scan
     * reads `ScanScreen.kt`, and printing the paper again names a grouping primitive the moment the
     * chip stops calling [PersianNumberUtil.toPersianAmount] — see the `PINNED_SOURCES` list there.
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
     * A refusal the vision engine builds at runtime is still a figure the user reads.
     *
     * `ReceiptVisionScanner.parseModelJson` is a companion helper with no Bitmap and no network, so a
     * JVM test can open the very sentence the scan screen prints — and the name scan cannot, because
     * the digits are interpolated at runtime rather than written into a `Text(`. Each money refusal
     * must therefore carry the funnel's own spelling of its figure, and no Latin digit or comma may
     * survive in a Persian sentence: `ScanScreen.kt:584` prints `problemFa` into a `NoticeBanner`.
     */
    @Test
    fun everyVisionRefusalSpellsItsFigureThroughTheFunnel() {
        // Fixtures are Latin on purpose: an ASCII figure is exactly what the engine must not print.
        val unparseable = """{"raw_text":"store","amount_rial":"99999999999999999999"}"""
        val negative = """{"raw_text":"store","amount_rial":-1500000}"""
        val cardNumber = """{"raw_text":"store","amount_rial":6037991812345678}"""

        val refusals = listOf(unparseable, negative, cardNumber).map { json ->
            val result = ReceiptVisionScanner.parseModelJson(json)
            assertTrue("no refusal was built for $json -> $result", result is VisionScanResult.MalformedModelOutput)
            (result as VisionScanResult.MalformedModelOutput).problemFa.orEmpty()
        }

        assertTrue("the refused figure must be quoted as the funnel spells it -> ${refusals[0]}",
            refusals[0].contains(PersianNumberUtil.toPersianDisplay("99999999999999999999")))
        assertTrue("the negative amount must read through the funnel -> ${refusals[1]}",
            refusals[1].contains(PersianNumberUtil.toPersianAmount(-1_500_000L)))
        assertTrue("the ceiling must read through the funnel -> ${refusals[2]}",
            refusals[2].contains(PersianNumberUtil.toPersianAmount(ReceiptVisionScanner.MAX_ACCEPTED_RIAL)))

        refusals.forEach { refusal ->
            assertFalse("a Latin digit reached a Persian refusal -> $refusal", refusal.any { it in '0'..'9' })
            assertFalse("a Latin grouping comma reached a Persian refusal -> $refusal", refusal.contains(','))
        }
    }

    /**
     * A re-inline stays byte-identical, so no assertion on values can catch it — that is exactly how
     * B-16 closed with four copies of the rule still in the tree. This reads the sources themselves,
     * from `app/src/main/java/com/rialkhan/app` down (B-23: `data/`, `domain/` and `MainActivity.kt`
     * were unpoliced), on two rules:
     *
     *  - outside the two files that own them, no source may **name** the engine's grouping primitives
     *    — `toPersianGrouping`, `formatWithCommas` and, since B-23, `toPersianDigits` too, which is the
     *    name the reverted OCR chip slipped past. The engine's string-input funnel name,
     *    `PersianNumberUtil.toPersianDisplay`, is not in that list: restating the rule is what a display
     *    site must not do, calling it is what every layer is for — and a name ban alone once dragged a
     *    view helper into `data/` and into the ViewModel to satisfy it;
     *  - no `Text(` may be handed a grouped figure carrying a **foreign mark** — a Latin `,` or an
     *    Arabic `،` between two digits — because a figure typed straight into a literal never passes a
     *    funnel at all, and B-16 was about the mark the app shows, not only the call that builds it.
     *
     * Exemptions are by relative path, never by file name, so a second `UiKit.kt` inherits nothing.
     */
    @Test
    fun noDisplaySourceRestatesTheGroupingRule() {
        val root = policedSources()
        val readPaths = mutableSetOf<String>()
        val offenders = mutableListOf<String>()

        root.walkTopDown().forEach { file ->
            if (!file.isFile || file.extension != "kt") return@forEach
            val path = file.relativeTo(root).invariantSeparatorsPath
            readPaths += path
            if (path in OWNED_PATHS) return@forEach

            var code = codeOnly(file.readText())
            PINNED_CALLS[path]?.forEach { call -> code = code.replace(call, "") }
            val named = BANNED_NAMES.filter { code.contains(it) }
            val marks = shownArguments(code).filter { FOREIGN_GROUPING_MARK.containsMatchIn(it) }
            if (named.isNotEmpty() || marks.isNotEmpty()) {
                offenders += "$path -> names $named, prints $marks"
            }
        }

        PINNED_SOURCES.forEach { assertTrue("the scan never read $it under $root", it in readPaths) }
        assertTrue("a display site restates the grouping rule -> $offenders", offenders.isEmpty())
    }

    private companion object {
        /** The figures B-16 and B-19 measured: the residue row, the group boundary, the ceiling. */
        val FIGURES = listOf(0L, 5L, 999L, 1_000L, 1_485_000L, 14_850_000L, 987_654_321L, Long.MAX_VALUE)

        /** The unit word the card and the bento tile print after the funnel's own string. */
        const val RIAL_UNIT = " ریال"

        /**
         * All three halves of the recipe (`toPersianDigits` included) are banned outside the files that
         * own them. The glyph map is the one the scan used to miss, and the one B-19 was filed for:
         * `toPersianDigits(candidate.formattedText)` printed the receipt's own commas and stayed green.
         */
        val BANNED_NAMES = listOf("toPersianGrouping(", "formatWithCommas(", "toPersianDigits(")

        /**
         * The two files that may name them, by path under the scan root.
         *
         * `domain/engine/PersianNumberUtil.kt` declares all three: `formatWithCommas` is the ASCII
         * machine string that `formattedRial` / `formattedToman` and SPEC.md are pinned to,
         * `toPersianAmount` is the one body every displayed money figure forwards to, and
         * `toPersianDisplay` is its string-input sibling. `ui/components/UiKit.kt` is the display
         * layer's own file: its `persianDigits` forwards to that sibling and names none of the three,
         * while the non-money figures (a percent, a row count, a timestamp, a keypad label, a
         * character limit) go through it instead of naming the engine.
         */
        val OWNED_PATHS = listOf("domain/engine/PersianNumberUtil.kt", "ui/components/UiKit.kt")

        /**
         * One call the scan cuts out rather than flags, pinned by path and by its exact text: the
         * manual field's echo of text the engine *refused*. `ManualInputScreen.kt:152` runs only when
         * `parseAmount` returned null, so there is no amount there to group — and a paste the field
         * cannot read (a figure longer than `Long`, or plain letters) keeps the punctuation it arrived
         * with. Routing it through `UiKit.persianDigits` would rewrite that typed `,` to U+066C, which
         * changes what the user sees without changing any money. Any *other* `toPersianDigits(` in that
         * file is still an offender, and so is every `Text(` literal in it.
         */
        val PINNED_CALLS = mapOf(
            "ui/screens/ManualInputScreen.kt" to listOf("PersianNumberUtil.toPersianDigits(inputText)"),
        )

        /**
         * The sites B-16 named, B-19 closed and B-23 found unpoliced — a scan that read none of them
         * proves nothing, so the walk records the paths it opened and this list is asserted against it.
         */
        val PINNED_SOURCES = listOf(
            "MainActivity.kt",
            "data/media/ReceiptMediaStore.kt",
            "ui/components/AdvancedInvoiceCard.kt",
            "ui/components/BentoGridDashboard.kt",
            "ui/components/UiKit.kt",
            "ui/screens/HistoryScreen.kt",
            "ui/screens/ManualInputScreen.kt",
            "ui/screens/ScanScreen.kt",
            "ui/viewmodel/MainViewModel.kt",
        )

        /** A comma — Latin U+002C or Arabic U+060C — sitting between two digits: a mark from the paper. */
        val FOREIGN_GROUPING_MARK =
            Regex("[0-9\u0660-\u0669\u06F0-\u06F9][,\u060C][0-9\u0660-\u0669\u06F0-\u06F9]")

        val LINE_COMMENT = Regex("//[^\\n\\r]*")

        /** The sources are a tree inside the module, so the test reads them from disk — never a device. */
        fun policedSources(): File {
            val fromModule = File("src/main/java/com/rialkhan/app")
            val fromRoot = File("app/src/main/java/com/rialkhan/app")
            return when {
                fromModule.isDirectory -> fromModule
                fromRoot.isDirectory -> fromRoot
                else -> throw IllegalStateException(
                    "no sources under ${System.getProperty("user.dir")} — this test would " +
                        "otherwise pass by reading nothing",
                )
            }
        }

        /**
         * Code only, line by line: a line is dropped when its own trimmed content starts with a double
         * slash, a star, a slash-star or a star-slash, and a slash-star opens a block only when it is
         * the first thing on the line. The old pass deleted slash-star-to-star-slash spans with one
         * regex instead, so the slash-star inside the two image MIME wildcards — `"image/"` followed by
         * a star, at `AssistantScreen.kt:265` and `ScanScreen.kt:338` — opened a block *inside real
         * code* and every line up to the next star-slash went unread: 420 lines across this tree.
         *
         * A quote of the dead recipe stays a quote, not a call: `GlassComponents.kt:253` and
         * `HistoryScreen.kt:448` keep that wording in whole-line comments.
         */
        fun codeOnly(text: String): String {
            val kept = StringBuilder()
            var insideBlock = false
            for (line in text.lineSequence()) {
                val trimmed = line.trim()
                if (insideBlock) {
                    if (trimmed.startsWith("*/")) insideBlock = false
                    continue
                }
                if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("*/")) continue
                if (trimmed.startsWith("/*")) {
                    insideBlock = !trimmed.endsWith("*/")
                    continue
                }
                kept.append(LINE_COMMENT.replace(line, "")).append('\n')
            }
            return kept.toString()
        }

        /**
         * The argument list of every `Text(` call, read to its own closing bracket so a figure written
         * three lines under its `Text(` is still seen. `TextField(` carries no `Text(` substring, so the
         * hits are the composables that print text and nothing else.
         */
        fun shownArguments(code: String): List<String> {
            val arguments = mutableListOf<String>()
            var from = 0
            while (true) {
                val open = code.indexOf("Text(", from)
                if (open < 0) break
                var cursor = open + 4
                var depth = 0
                while (cursor < code.length) {
                    val char = code[cursor]
                    if (char == '(') depth++
                    if (char == ')') {
                        depth--
                        if (depth == 0) break
                    }
                    cursor++
                }
                val close = if (depth == 0) cursor else code.length
                arguments += code.substring(open + 5, close.coerceAtLeast(open + 5))
                from = open + 5
            }
            return arguments
        }
    }
}
