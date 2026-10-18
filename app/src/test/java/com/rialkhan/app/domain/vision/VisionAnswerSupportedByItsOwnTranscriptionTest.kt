package com.rialkhan.app.domain.vision

import com.rialkhan.app.ui.screens.UnverifiedFieldNotInAnswerFa
import com.rialkhan.app.ui.screens.unverifiedFieldCaveatsFa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-68 - a vision answer's amount must be supported by the same answer's own transcription.
 *
 * Measured on emulator-5554 through the gallery path: the slip printed 5,000,000 Rial and the app
 * showed 1,247,468 Rial, spelled out in words, with a different company name, an 8-digit tracking
 * number where the slip carries 6 digits, and a date that is not on the slip. The deciding fact in
 * the register row is that the chosen amount appears nowhere in the `raw_text` the same model answer
 * transcribed - [ReceiptVisionScanner.parseModelJson] checked the number's shape and range, and never
 * asked whether the text it was supposedly read from mentions it.
 *
 * All eleven cases pour a JSON answer into that one seam on a bare JVM: no Android, no Robolectric, no
 * Bitmap, no network, no Gradle from this side.
 *
 * B-75 - the last four cases close what B-72's run equality left open, on three inputs measured by
 * running the shipped parser (docs/reports/raw/vision-lane-02-controller-ran-three-of-the-thirteen-findings.txt).
 * Run equality says a support figure has to BE one whole number of the transcription; it never asked
 * which line that number came from, or what unit word sat beside it, or whether the paper grouped its
 * figure with spaces instead of commas. Three measurements: an answer claiming 1,500,000 Rial was
 * accepted on a line printing 150,000 and labelling it Rial (the tenth arm, the ten-times error
 * mirrored); the same claim was accepted on a line printing "tracking: 1500000", where those digits are
 * the tracking code's own value and nowhere else; and the same figure written "1 500 000" - which the
 * amount field itself parses - was refused with a sentence naming it as found nowhere. Each of the three
 * new rules carries its own proof that the door B-72 closed stays closed: a neighbour, a ten-times
 * figure and a card number, each reprinted with spaces or as another field's value, is still refused,
 * and each honest spelling beside it is still accepted.
 *
 * B-72 - the last three cases close a hole the first four left open. The guard used to look for the
 * amount's support figures as a SUBSTRING of the key this app prints with, and that key drops its
 * thousands separators, so a longer neighbour (1,150,000 for 1,500,000), a ten-times figure (15,000,000
 * Rial for 1,500,000, which is that same sum in Toman) and the digits of an unrelated field (a card
 * number) could each vouch for a figure the slip never showed. A witness is now a WHOLE digit run of the
 * key. These three cases hold that rule from both sides - each refuses the false witness and accepts the
 * honest spelling beside it - so the rule cannot be satisfied by refusing everything.
 *
 * Deliberate breaks, one per case, and which case reddens:
 *  1. delete the support check in `parseModelJson` -
 *     [anAmountThatItsOwnTranscriptionDoesNotCarryIsRefusedWithTheNewSentence] reddens on both the
 *     refusal branch and the wording;
 *  2. keep the check but compare against the raw `raw_text` without normalising digits or grouping
 *     marks - [theSameAmountWrittenInPersianDigitsWithAGroupingMarkIsAccepted] reddens on every
 *     Persian spelling while a Latin fixture would still pass, which is exactly the gap B-68 fell
 *     through;
 *  3. drop the Toman arm of `amountSupportFigures` (check only `amount.toString()`) -
 *     [aTomanOnlyTranscriptionSupportsTheMatchingRialAmount] reddens on the round case; drop only the
 *     sub-Toman-tail arm and its decimal case reddens;
 *  4. blank or drop an unsupported field instead of only recording it, or stop computing
 *     `unverifiedFields` - [aFieldTheTranscriptionDoesNotCarryIsMarkedUnverifiedWhileOneItCarriesIsNot]
 *     reddens, the first on the value it expects to survive, the second on the list;
 *  5. make the field check always report every field - the same fourth case reddens on its second
 *     fixture, where the transcription does carry all three values.
 *  6. compare the support figures by containment again instead of against the whole digit runs of the
 *     key (the shipped B-68 rule) - each of the three B-72 cases reddens on its own refusal while its
 *     counterpart stays green, which is what proves the break is in the check and not in the fixtures;
 *  7. take those runs from `raw_text` instead of from the output of
 *     [ReceiptVisionScanner.transcriptionKey] - [theSameAmountWrittenInPersianDigitsWithAGroupingMarkIsAccepted]
 *     reddens on the U+066C spelling and [aTomanOnlyTranscriptionSupportsTheMatchingRialAmount] on the
 *     comma-grouped one, because the raw text still carries the mark and cuts a genuine figure in three.
 * B-75 adds four cases and B-80 a fifth. Every break 8 to 12 below has been TAKEN on the tree that
 * ships, and the red counts are recorded from those runs, not predicted:
 *  8. answer the tenth arm wherever it matches, i.e. drop the unit question
 *     [ReceiptVisionScanner.amountHasTranscriptionWitness] asks of it - measured: FIVE cases reddened
 *     (12 completed, 5 failed), because every case in this group deliberately carries a tenth figure on
 *     a Rial or unit-less line. So this break proves the unit question is load-bearing but attributes
 *     it to no single case - which is exactly why breaks 11 and 12 exist.
 *  8b. refuse the tenth arm outright instead - measured: FOUR cases reddened, among them
 *     [aTomanOnlyTranscriptionSupportsTheMatchingRialAmount], which is what says the break is in the
 *     tenth arm and not in the fixtures.
 *  9. let a run that is another reported field's value stand as a witness - measured: ONE case reddened,
 *     [aWholeRunThatIsAnotherFieldsValueDoesNotSupportTheAmountButTheSameRunOnAUnitLineDoes], on its refusal.
 *  9b. the opposite break, dropping such a run with no exception - measured: the SAME case reddened, on
 *     its accepted half: a slip whose amount happens to equal its tracking code keeps a witness only
 *     because the same digits also stand where the paper names a unit.
 * 10. refuse a figure grouped with spaces, i.e. drop the weld - measured: TWO cases reddened,
 *     [aFigureGroupedBySpacesSupportsTheAmountTheSameWayCommasDo] on its space spellings and
 *     [groupingSpacesWeldNoTwoNumbersIntoOneWitness], which is honest: the containment case asserts the
 *     welded shape of a neighbour figure too, so it depends on the weld being present and correct.
 * 10b. loosen the weld to "drop every space" instead - measured: ONE case reddened,
 *     [groupingSpacesWeldNoTwoNumbersIntoOneWitness] on its "1500 000" assertion, because two numbers
 *     printed side by side fuse into the amount - the one way this item could hand back the
 *     containment hole B-72 closed.
 * 11. (B-80) remove the both-words presence rule from [ReceiptVisionScanner.unitBesideRun] and let the
 *     helper answer the nearer token again - measured: ONE case reddened,
 *     [aTenthRunIsRefusedWhenItsLineNamesNoUnitOrNamesBothWordsAndAcceptedWhenItNamesOnlyToman], and only
 *     through its PLAIN (ungrouped) fixture: on a comma-grouped line the helper cannot place the run at
 *     all, so those refusals come from the missing index and would survive this break. That asymmetry is
 *     the substance of row B-80, not a detail of this list.
 *
 * Every Persian string this file compares against is written as codepoint escapes so the file stays
 * pure ASCII, as the contract requires. The escapes were sliced from the strings already on disk -
 * the receipt prompt in `ReceiptVisionScanner.kt`, the unit words in `ReceiptVisionScanner.kt`, the
 * shop word in the existing vision test - never retyped from memory. Refusals are asserted against
 * [ReceiptVisionScanner.amountNotInTranscriptionProblemFa], the function production builds them with,
 * plus escaped fragments that pin the codepoints a reworded sentence would have to keep.
 */
class VisionAnswerSupportedByItsOwnTranscriptionTest {

    // -- Persian fragments, ASCII-escaped ------------------------------------------------------

    /** "Supermarket Baran" - the store name the prompt's own example answer uses. */
    private val storeNameFa = "\u0633\u0648\u067e\u0631\u0645\u0627\u0631\u06a9\u062a \u0628\u0627\u0631\u0627\u0646"

    /** "shop" - a second store name, used for a value the transcription does not carry. */
    private val otherStoreFa = "\u0641\u0631\u0648\u0634\u06af\u0627\u0647"

    /** "amount payable" - the label the prompt's example line puts in front of the figure. */
    private val payableLabelFa = "\u0645\u0628\u0644\u063a \u0642\u0627\u0628\u0644 \u067e\u0631\u062f\u0627\u062e\u062a"

    /** "date" */
    private val dateLabelFa = "\u062a\u0627\u0631\u06cc\u062e"

    /** "Rial" and "Toman", read from the one place both engines take them from. */
    private val rialFa = "\u0631\u06cc\u0627\u0644"
    private val tomanFa = "\u062a\u0648\u0645\u0627\u0646"

    /** "is not found" - the words only the new refusal sentence carries. */
    private val notFoundPhraseFa = "\u067e\u06cc\u062f\u0627 \u0646\u0645\u06cc\u200c\u0634\u0648\u062f"

    /** "the claim of a successful read is not accepted" - the shared refusal tail. */
    private val refusalTailFa =
        "\u0627\u062f\u0639\u0627\u06cc \u062e\u0648\u0627\u0646\u0634 \u0645\u0648\u0641\u0642 \u067e\u0630\u06cc\u0631\u0641\u062a\u0647 \u0646\u0645\u06cc\u200c\u0634\u0648\u062f"

    /** "was empty" - the empty-`raw_text` refusal, which must not be what answers here. */
    private val emptyTextPhraseFa = "\u062e\u0627\u0644\u06cc \u0628\u0648\u062f"

    /** U+066C, the Persian thousands separator this app itself prints; U+066B, its decimal mark. */
    private val thousandsMark = "\u066c"
    private val decimalMark = "\u066b"

    /** The figure the app showed for a slip that said otherwise, and the one it should have shown. */
    private val chosenAmount = 1_247_468L
    private val printedAmount = 5_000_000L

    // -- fixtures ------------------------------------------------------------------------------

    /** [value]'s digits as Persian glyphs, grouped every three digits with [mark]. */
    private fun persianGrouped(value: Long, mark: String): String {
        val digits = value.toString()
        val out = StringBuilder()
        for ((index, char) in digits.withIndex()) {
            if (index > 0 && (digits.length - index) % 3 == 0) out.append(mark)
            out.append('\u06f0' + (char - '0'))
        }
        return out.toString()
    }

    /** The same digits written as the model writes them: one line of receipt text, one figure. */
    private fun transcriptionWith(figures: String, unit: String): String =
        "$storeNameFa\\n$payableLabelFa: $figures $unit"

    /**
     * The controller's probe fixture, reproduced verbatim: an ASCII shop word and an ASCII amount
     * label, so a B-75 case can say "this is the input that was measured" rather than a Persian line
     * nobody ran. Only the unit word is Persian, escaped like everything else in this file, because it
     * is the fact these three cases are about.
     */
    private fun probeLine(figures: String, unit: String): String =
        "SuperMarket\\namount payable: $figures $unit"

    private fun answer(
        rawText: String,
        amount: Long,
        store: String? = null,
        tracking: String? = null,
        dateTime: String? = null,
    ): String = buildString {
        append("{\"raw_text\":\"").append(rawText).append("\"")
        append(",\"amount_rial\":").append(amount)
        store?.let { append(",\"store_name\":\"").append(it).append("\"") }
        tracking?.let { append(",\"tracking_code\":\"").append(it).append("\"") }
        dateTime?.let { append(",\"date_time\":\"").append(it).append("\"") }
        append("}")
    }

    private fun recognised(result: VisionScanResult, message: String): ReceiptReading {
        val reading = result as? VisionScanResult.Recognised
        assertTrue("$message - the parser said: $result", reading != null)
        return reading!!.reading
    }

    /**
     * B-72 - the answer is refused, and refused for the one reason: the same sentence production builds
     * for an unsupported amount, naming the figure, and not the empty-`raw_text` complaint and not a
     * format complaint. Shared by the three holes so each case says only what is new about it.
     */
    private fun assertUnsupportedAmountIsRefused(json: String, amount: Long, message: String) {
        val result = ReceiptVisionScanner.parseModelJson(json)
        val malformed = result as? VisionScanResult.MalformedModelOutput
        assertTrue("$message - the parser said: $result", malformed != null)

        val problem = malformed!!.problemFa.orEmpty()
        assertEquals("$message - the refusal is not the one sentence production builds for this",
            ReceiptVisionScanner.amountNotInTranscriptionProblemFa(amount), problem)
        assertTrue("$message - the refusal does not say the figure is missing from the text it read: $problem",
            problem.contains(notFoundPhraseFa))
        assertTrue("$message - the refusal does not name the figure it could not find: $problem",
            problem.contains(amount.toString()) ||
                problem.contains(persianGrouped(amount, thousandsMark)))
        assertTrue("$message - the refusal does not point at the transcription: $problem",
            problem.contains("raw_text"))
        assertFalse("$message - the empty-raw_text refusal was reused for a non-empty transcription: $problem",
            problem.contains(emptyTextPhraseFa))
    }

    // -- (a) an amount its own transcription does not carry ----------------------------------------

    /**
     * The defect, as measured. The transcription says 5,000,000 Rial, the answer claims 1,247,468
     * Rial, and that claim is refused - with a sentence that says which number went unsupported, not
     * a blank and not the generic format complaint. The second half of the case is what keeps the
     * rule from being "refuse everything": hand the same transcription its own figure and the reading
     * is accepted with that figure intact.
     *
     * Under B-72's run equality this case still holds from both ends: 5,000,000 is transcribed as one
     * number, so the key leaves the single run `5000000` and the Rial arm equals it exactly, while the
     * invented figure offers `1247468` and `124746.8` - neither of which is any run of that key, rather
     * than merely absent from it as before.
     */
    @Test
    fun anAmountThatItsOwnTranscriptionDoesNotCarryIsRefusedWithTheNewSentence() {
        val transcription = transcriptionWith(persianGrouped(printedAmount, ","), rialFa)
        val json = answer(transcription, chosenAmount)

        val refused = ReceiptVisionScanner.parseModelJson(json)
        val malformed = refused as? VisionScanResult.MalformedModelOutput
        assertTrue("an amount nowhere in the transcription was accepted as a reading: $refused",
            malformed != null)

        val problem = malformed!!.problemFa.orEmpty()
        assertEquals("the refusal is not the one sentence production builds for this",
            ReceiptVisionScanner.amountNotInTranscriptionProblemFa(chosenAmount), problem)
        assertTrue("the refusal does not say the amount is missing from the text it read: $problem",
            problem.contains(notFoundPhraseFa))
        assertTrue("the refusal does not name the figure it could not find: $problem",
            problem.contains(chosenAmount.toString()) ||
                problem.contains(persianGrouped(chosenAmount, thousandsMark)))
        assertTrue("the refusal does not point at the transcription: $problem", problem.contains("raw_text"))
        assertTrue("a refusal with no sentence tells the user nothing: $problem",
            problem.contains(refusalTailFa))
        assertFalse("the empty-raw_text refusal was reused for a non-empty transcription: $problem",
            problem.contains(emptyTextPhraseFa))
        assertFalse("an unsupported amount still reached the screen",
            refused is VisionScanResult.Recognised)
        assertEquals("the raw answer is not kept for diagnostics", json, malformed.raw)

        val supported = recognised(
            ReceiptVisionScanner.parseModelJson(answer(transcription, printedAmount)),
            "the amount the transcription does carry was refused",
        )
        assertEquals(printedAmount, supported.amountRial)
    }

    // -- (b) Persian digits and a thousands separator ---------------------------------------------

    /**
     * The support check compares digits, not glyphs: the transcription is written by the model and
     * the same figure arrives as Latin digits, as Persian digits with the ASCII comma the prompt's
     * own example uses, or as Persian digits with the U+066C mark this app prints with. All three are
     * the same number on the paper, so all three support it. Skipping the normalisation reddens the
     * Persian spellings while looking green on a Latin fixture.
     *
     * This is the case B-72's fix was nearly broken by: a run taken from the raw text would cut the
     * grouped spellings at their mark and leave `1500000` in three pieces. Taking the runs from the key
     * instead is what keeps all four spellings one whole run each, so every one of them still supports
     * the same amount - and none of them is two numbers welded together, which is why they pass equality
     * and not just containment.
     */
    @Test
    fun theSameAmountWrittenInPersianDigitsWithAGroupingMarkIsAccepted() {
        val amount = 1_500_000L
        val spellings = listOf(
            "1500000",
            persianGrouped(amount, ","),
            persianGrouped(amount, thousandsMark),
            persianGrouped(amount, ""),
        )
        assertTrue("a fixture set that is all Latin digits would not prove normalisation runs",
            spellings.any { it.any { char -> char.code in 0x06f0..0x06f9 } })

        for (figures in spellings) {
            val reading = recognised(
                ReceiptVisionScanner.parseModelJson(answer(transcriptionWith(figures, rialFa), amount)),
                "the figure written as \"$figures\" did not support the same amount",
            )
            assertEquals(amount, reading.amountRial)
            assertTrue("the transcription was not handed back with the reading",
                reading.rawText.contains(figures))
        }
    }

    // -- (c) a Toman-only transcription ----------------------------------------------------------

    /**
     * A slip priced in Toman is transcribed in Toman, and the answer still reports Rial: 1,500,000
     * Rial is supported by a transcription that says 150,000 Toman and never prints 1500000. The
     * second fixture is the shape that cannot be a whole division - 1,247,468 Rial is 124,746.8
     * Toman, and the transcription carries the sub-Toman digit after the Persian decimal mark.
     * Dropping the Toman arm of `amountSupportFigures` reddens the first, dropping its tail arm
     * reddens the second.
     *
     * Run equality keeps both, which is the point of the tail being part of a run and not a second run:
     * the key turns the Persian decimal mark into a dot, so the first fixture is the single run `150000`
     * - exactly the Toman arm, on a line whose other digits never fuse with it - and the second is the
     * single run `124746.8`, exactly the tail arm as `amountSupportFigures` spells it. Had the runs been
     * plain digit strings the tail figure would have split into `124746` and `8` and this case would have
     * reddened for a correct reading; that is why the split is not made.
     */
    @Test
    fun aTomanOnlyTranscriptionSupportsTheMatchingRialAmount() {
        val amount = 1_500_000L
        val tomanFigures = transcriptionWith(persianGrouped(amount / 10L, ","), tomanFa)
        assertFalse("the fixture carries the Rial figure, so the Toman branch was never exercised",
            ReceiptVisionScanner.transcriptionKey(tomanFigures).contains(amount.toString()))

        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(tomanFigures, amount)),
            "a Toman-only transcription did not support the matching Rial amount",
        )
        assertEquals(amount, reading.amountRial)

        val tailAmount = 1_247_468L
        val tailDigit = '\u06f0' + (tailAmount % 10L).toInt()
        val tomanWithTail = persianGrouped(tailAmount / 10L, ",") + decimalMark + tailDigit
        val tailReading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(transcriptionWith(tomanWithTail, tomanFa), tailAmount)),
            "a Toman figure with its sub-Toman digit did not support the Rial amount it was read from",
        )
        assertEquals(tailAmount, tailReading.amountRial)
    }

    // -- (d) the other fields are labelled, never edited ------------------------------------------

    /**
     * `store_name`, `tracking_code` and `date_time` keep whatever the model returned - the screen
     * still shows them - but the reading records which of those the transcription does not carry, so
     * the next step in the register can stop calling them fact. The tracking code and the date here
     * are supported across a digit-script change (the slip line is Persian glyphs, the field is
     * Latin), and only the invented store name is flagged. The second fixture is the same answer with
     * that name written into the transcription: nothing is flagged, and no value is blanked either
     * way.
     *
     * B-72 does not reach this case, and that is deliberate: the field check stays containment, because a
     * name or a date is not a number and has no run to be equal to. The amount itself still clears the
     * guard the honest way - the grouped Persian figure in the fixture is one whole run `1500000` in the
     * key, with the date and tracking digits sitting in their own runs beside it, separated by newlines
     * and spaces the key keeps.
     */
    @Test
    fun aFieldTheTranscriptionDoesNotCarryIsMarkedUnverifiedWhileOneItCarriesIsNot() {
        val amount = 1_500_000L
        val dateFigures = "\u06f1\u06f4\u06f0\u06f3/\u06f0\u06f7/\u06f1\u06f2"
        val trackingFigures = "\u06f1\u06f2\u06f3\u06f4\u06f5\u06f6\u06f7"
        val body = "$dateLabelFa: $dateFigures\\n" + transcriptionWith(persianGrouped(amount, ","), rialFa) +
            "\\n" + trackingFigures
        val json = answer(body, amount, store = otherStoreFa, tracking = "1234567", dateTime = dateFigures)

        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(json),
            "a supported amount with an unsupported store name did not reach the parser",
        )
        assertEquals("the unverified list is not just the field the transcription does not carry",
            listOf("store_name"), reading.unverifiedFields)
        assertEquals("an unsupported value was blanked instead of only being labelled",
            otherStoreFa, reading.storeName)
        assertEquals("a supported tracking code was dropped", "1234567", reading.trackingCode)
        assertEquals("a supported date was dropped", dateFigures, reading.dateTime)
        assertEquals("the amount itself is stored the way it always was", amount, reading.amountRial)

        val writtenIn = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer("$body\\n$otherStoreFa", amount, store = otherStoreFa,
                    tracking = "1234567", dateTime = dateFigures),
            ),
            "the same answer with the store name in its transcription did not parse",
        )
        assertEquals("a field the transcription carries was still reported as unverified: " +
            writtenIn.unverifiedFields, emptyList<String>(), writtenIn.unverifiedFields)
    }

    /**
     * B-70 - the list recorded above is now read by the panel the screen already renders, so an invented
     * store name stops being printed in silence. The card's own label (`StoreLabelFa`) is private to
     * `ScanScreen.kt` and cannot be named from here, so the case pins the shape against what production
     * builds rather than a copy: the invented name comes back as exactly ONE line, that line opens with the
     * guillemets the sentence reserves for a field's own label, what sits between them is not blank, and it
     * still carries the words that say the value was not found (escaped codepoints sliced from the sentence
     * itself, read at runtime from `UnverifiedFieldNotInAnswerFa`). Two sibling readings of the same answer - one with the tracking digits missing
     * from the transcription, one with the date line missing - then show that the store line is neither of
     * the other two, so two arms of the key-to-label mapping cannot be swapped or folded together without
     * reddening here, while the words after the closing guillemet stay identical for all three: the caveats
     * differ only in the field they name.
     */
    @Test
    fun theFieldTheTranscriptionDoesNotCarryIsNamedByTheCaveatLineItReaches() {
        val amount = 1_500_000L
        val dateFigures = "\u06f1\u06f4\u06f0\u06f3/\u06f0\u06f7/\u06f1\u06f2"
        val trackingFigures = "\u06f1\u06f2\u06f3\u06f4\u06f5\u06f6\u06f7"
        val amountLine = transcriptionWith(persianGrouped(amount, ","), rialFa)
        val dateLine = "$dateLabelFa: $dateFigures\\n"

        val storeCaveat = caveatFor(dateLine + amountLine + "\\n" + trackingFigures, amount, dateFigures)
        assertTrue("the store caveat opens with no guillemet: $storeCaveat",
            storeCaveat.startsWith("\u00ab"))
        val labelFa = storeCaveat.substringAfter("\u00ab").substringBefore("\u00bb")
        assertTrue("the store caveat wraps a blank label: $storeCaveat", labelFa.isNotBlank())
        assertTrue("the store caveat lost the words saying the value was not found: $storeCaveat",
            storeCaveat.endsWith(UnverifiedFieldNotInAnswerFa.substringAfter("\u00bb")))

        val trackingCaveat = caveatFor(dateLine + amountLine + "\\n" + otherStoreFa, amount, dateFigures)
        val dateCaveat = caveatFor("$amountLine\\n$trackingFigures\\n$otherStoreFa", amount, dateFigures)
        assertNotEquals("the store caveat is word for word the tracking caveat, so the key does not pick the " +
            "card's own label", trackingCaveat, storeCaveat)
        assertNotEquals("the store caveat is word for word the date caveat, so the key does not pick the " +
            "card's own label", dateCaveat, storeCaveat)
        assertEquals("only the field named inside the guillemets changes, never the sentence after it",
            storeCaveat.substringAfter("\u00bb"), trackingCaveat.substringAfter("\u00bb"))
        assertEquals("only the field named inside the guillemets changes, never the sentence after it",
            storeCaveat.substringAfter("\u00bb"), dateCaveat.substringAfter("\u00bb"))
    }

    /**
     * B-70 - the other side of the same wire, on the fixture the case above already uses for a clean
     * reading: when the transcription does carry every value the model reported, the panel gains NO line, so
     * an honest slip is shown exactly as it was shown before this wiring existed.
     */
    @Test
    fun aReadingWhoseTranscriptionCarriesEveryReportedValueGainsNoCaveatLine() {
        val amount = 1_500_000L
        val dateFigures = "\u06f1\u06f4\u06f0\u06f3/\u06f0\u06f7/\u06f1\u06f2"
        val trackingFigures = "\u06f1\u06f2\u06f3\u06f4\u06f5\u06f6\u06f7"
        val body = "$dateLabelFa: $dateFigures\\n" + transcriptionWith(persianGrouped(amount, ","), rialFa) +
            "\\n" + trackingFigures
        val writtenIn = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer("$body\\n$otherStoreFa", amount, store = otherStoreFa,
                    tracking = "1234567", dateTime = dateFigures),
            ),
            "the same answer with the store name in its transcription did not parse",
        )

        assertEquals("a reading the transcription supports gained a caveat line",
            emptyList<String>(), unverifiedFieldCaveatsFa(writtenIn))
    }

    /**
     * B-70 - the one caveat line the panel is handed for an answer that reports all three fields, with the
     * given text as its own transcription. The three fixtures differ only in which reported value the
     * transcription leaves out.
     */
    private fun caveatFor(rawText: String, amount: Long, dateFigures: String): String {
        val caveats = unverifiedFieldCaveatsFa(
            recognised(
                ReceiptVisionScanner.parseModelJson(
                    answer(rawText, amount, store = otherStoreFa, tracking = "1234567",
                        dateTime = dateFigures),
                ),
                "an answer reporting all three fields did not parse",
            ),
        )
        assertEquals("the panel got other than one caveat line for: $rawText", 1, caveats.size)
        return caveats.single()
    }

    // -- (e) a neighbour's digits are not the amount (B-72) ------------------------------------------

    /**
     * B-72, hole one - the support figures used to be looked for as a SUBSTRING of the key, and the key
     * has already dropped the thousands separators. A slip printed at 1,150,000 therefore contained the
     * Toman arm of an answer claiming 1,500,000 (`150000` inside `1150000`), and the wrong figure walked
     * out as the supported one. The fixture pins that containment first, so the case cannot quietly stop
     * measuring it; then the same answer against the number printed whole on the same kind of line is
     * still accepted - the rule is equality with a whole digit run, not refusal of anything unfamiliar.
     */
    @Test
    fun aNeighbourNumberContainingTheFigureDoesNotSupportTheAmountButThePrintedOneDoes() {
        val amount = 1_500_000L
        val welded = transcriptionWith("1,150,000", rialFa)
        assertTrue("the fixture no longer carries the Toman figure inside a longer run, so containment is not tested",
            ReceiptVisionScanner.transcriptionKey(welded).contains((amount / 10L).toString()))

        assertUnsupportedAmountIsRefused(
            answer(welded, amount),
            amount,
            "a different number on the paper vouched for the amount through its digits",
        )

        val supported = recognised(
            ReceiptVisionScanner.parseModelJson(answer(transcriptionWith("1,500,000", rialFa), amount)),
            "the figure written whole on the slip did not support the amount it is",
        )
        assertEquals(amount, supported.amountRial)
    }

    // -- (f) the ten-times figure is not the amount (B-72) ------------------------------------------

    /**
     * B-72, hole two - the guard offers both the Rial and the Toman spelling as witnesses, and containment
     * turned that into the oldest error in this app certifying itself: a slip printed at 15,000,000 Rial
     * contains `1500000`, and 15,000,000 Rial IS 1,500,000 Toman, so a reading that moved the unit by one
     * place was confirmed by the very line it misread. The fixture pins both containments. The answer is
     * refused; then the same transcription is accepted for the amount it really shows, and the grouped
     * spelling of that bigger amount is accepted too - so the case is not "refuse the larger number".
     */
    @Test
    fun aFigureTenTimesTheAmountDoesNotSupportItEvenWhenThePaperCarriesBothSpellings() {
        val amount = 1_500_000L
        val tenTimes = transcriptionWith("15,000,000", rialFa)
        val key = ReceiptVisionScanner.transcriptionKey(tenTimes)
        assertTrue("the fixture no longer carries the Rial figure inside a longer run, so containment is not tested",
            key.contains(amount.toString()))
        assertTrue("the fixture no longer carries the Toman figure either",
            key.contains((amount / 10L).toString()))

        assertUnsupportedAmountIsRefused(
            answer(tenTimes, amount),
            amount,
            "a ten-times figure - the same sum in the other unit - vouched for the amount",
        )

        val shownOnThePaper = recognised(
            ReceiptVisionScanner.parseModelJson(answer(tenTimes, 15_000_000L)),
            "the amount the transcription really shows was refused",
        )
        assertEquals(15_000_000L, shownOnThePaper.amountRial)

        val exactSpelling = recognised(
            ReceiptVisionScanner.parseModelJson(answer(transcriptionWith("1,500,000", rialFa), amount)),
            "the amount written whole on the slip did not support itself",
        )
        assertEquals(amount, exactSpelling.amountRial)
    }

    // -- (g) digits in another field are not the amount (B-72) ---------------------------------------

    /**
     * B-72, hole three - a digit run belonging to an unrelated field vouched for the amount, because
     * containment does not care where inside the text the figure sits: the card number
     * 6037991815000021 carries `150000`, the Toman arm of 1,500,000. (The word in front of the digits is
     * ASCII on purpose - the field's language makes no difference to a digit run, and this file stays
     * pure ASCII.) The fixture pins that containment, the refusal proves the run is now read as what it
     * is - one number that is not the amount - and the second fixture keeps the honest case green: the
     * same slip with the amount printed whole beside the card number is accepted.
     */
    @Test
    fun digitsInsideAnUnrelatedFieldDoNotSupportTheAmountButAWholeRunOnTheSameSlipDoes() {
        val amount = 1_500_000L
        val cardOnly = "$storeNameFa\\ncard: 6037991815000021"
        assertTrue("the card number no longer contains the Toman figure, so containment is not tested",
            ReceiptVisionScanner.transcriptionKey(cardOnly).contains((amount / 10L).toString()))

        assertUnsupportedAmountIsRefused(
            answer(cardOnly, amount),
            amount,
            "the digits of another field vouched for the amount",
        )

        val withItsOwnRun = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer("card: 6037991815000021\\n" + transcriptionWith("1,500,000", rialFa), amount),
            ),
            "a transcription carrying the amount beside another field's digits did not support it",
        )
        assertEquals(amount, withItsOwnRun.amountRial)
    }

    // -- (h) the tenth arm has to be priced in Toman where it matched (B-75 F-01) ------------------------

    /**
     * B-75, hole one - the measured input, run against the shipped parser on 2026-10-14: the paper
     * prints 150,000 and labels it Rial, the answer claims 1,500,000, and the guard answered
     * RECOGNISED with unit=Rial. [ReceiptVisionScanner.amountSupportFigures] offers `150000` as the
     * Toman arm of almost every Rial figure, and the witness check never asked what unit word sat
     * beside the run that matched, so the tenth walked in ten times too large - the mirrored shape of
     * the oldest wrong-figure class in this app. RED against the code as it stands, at the refusal
     * below (the parser hands back a Recognised, and the helper's first assert is where it lands).
     *
     * The two fixtures after the refusal are what keep this from being "never trust a smaller number":
     * the same digits on a line priced in Toman still support the matching Rial amount - which is also
     * what [aTomanOnlyTranscriptionSupportsTheMatchingRialAmount] holds - and the amount printed whole
     * on a Rial line still supports itself.
     */
    @Test
    fun aRialLineAtOneTenthOfTheAmountDoesNotSupportItButATomanLineWithTheSameDigitsDoes() {
        val amount = 1_500_000L
        val rialLine = probeLine("150,000", rialFa)
        assertTrue("the fixture no longer prints one tenth of the amount as a whole run, so the tenth arm is not exercised",
            ReceiptVisionScanner.transcriptionDigitRuns(rialLine)
                .contains(ReceiptVisionScanner.amountSupportFigures(amount)[1]))

        assertUnsupportedAmountIsRefused(
            answer(rialLine, amount),
            amount,
            "a Rial line printed at one tenth of the amount vouched for the ten-times figure",
        )

        val tomanReading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(probeLine("150,000", tomanFa), amount)),
            "a slip priced in Toman stopped supporting the Rial amount it is",
        )
        assertEquals(amount, tomanReading.amountRial)
        assertEquals("the Toman line must still be read as Toman", AmountUnit.Toman, tomanReading.reportedUnit)

        val wholeOnARialLine = recognised(
            ReceiptVisionScanner.parseModelJson(answer(probeLine("1,500,000", rialFa), amount)),
            "the amount printed whole on its own Rial line was refused",
        )
        assertEquals(amount, wholeOnARialLine.amountRial)
        assertEquals(AmountUnit.Rial, wholeOnARialLine.reportedUnit)
    }

    // -- (i) another field's own value is not a witness (B-75 F-02) --------------------------------------

    /**
     * B-75, hole two - the measured input, accepted by the shipped parser: the only place the figure
     * stands whole is the tracking line, and that run vouched for the amount. B-72 cut runs out of the
     * normalised text with no record of which line one came from, so a tracking or date value printed
     * as its own standalone number stayed evidence even though the same answer reports it in
     * `tracking_code`. RED against the code as it stands, at the refusal below.
     *
     * Two doors behind that refusal. The honest one: a slip whose amount and tracking code really do
     * carry the same digits keeps its reading, because those digits also stand on a line where the
     * paper names a unit - the rule drops a field's value, it does not drop the figure. And the closed
     * one: another field's digits beside a ten-times Rial line still refuse the smaller claim, and the
     * figure the paper really shows is still accepted, so the rule does not manufacture refusals. Both
     * halves of that second door already hold today; they are here to be broken, not to be proven new.
     */
    @Test
    fun aWholeRunThatIsAnotherFieldsValueDoesNotSupportTheAmountButTheSameRunOnAUnitLineDoes() {
        val amount = 1_500_000L
        val tracking = "1500000"
        val body = "tracking: $tracking\\n" + probeLine("150,000", rialFa)
        assertTrue("the tracking line no longer carries the amount as one standalone run, so the hole is not exercised",
            ReceiptVisionScanner.transcriptionDigitRuns("tracking: $tracking").contains(tracking))

        assertUnsupportedAmountIsRefused(
            answer(body, amount, tracking = tracking),
            amount,
            "a whole digit run belonging to the tracking code vouched for the amount",
        )

        val sameDigitsOnBothLines = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer("tracking: $tracking\\n" + probeLine("1,500,000", rialFa), amount, tracking = tracking),
            ),
            "an amount that happens to equal the tracking code was refused on the line that names a unit",
        )
        assertEquals(amount, sameDigitsOnBothLines.amountRial)

        val card = "6037991815000021"
        val cardAndTenTimes = "card: $card\\n" + probeLine("15,000,000", rialFa)
        assertUnsupportedAmountIsRefused(
            answer(cardAndTenTimes, amount, tracking = card),
            amount,
            "another field's digits beside a ten-times Rial line walked the amount through",
        )
        val shownOnThePaper = recognised(
            ReceiptVisionScanner.parseModelJson(answer(cardAndTenTimes, 15_000_000L, tracking = card)),
            "the figure the transcription really shows was refused",
        )
        assertEquals(15_000_000L, shownOnThePaper.amountRial)
    }

    // -- (j) a figure grouped with spaces is the same figure (B-75 F-03) ----------------------------------

    /**
     * B-75, the third measurement - the same 1,500,000 written "1 500 000" on the amount line was
     * REFUSED with the sentence naming the figure as found nowhere in `raw_text`, while the amount
     * field itself parses that spelling because [com.rialkhan.app.domain.engine.PersianNumberUtil]
     * drops spaces. A space is a grouping mark on an Iranian slip, so the guard's own promise ("with or
     * without grouping marks") and its behaviour disagreed. RED against the code as it stands, at every
     * accepted fixture in this case; the refusals inside it already hold today.
     */
    @Test
    fun aFigureGroupedBySpacesSupportsTheAmountTheSameWayCommasDo() {
        val amount = 1_500_000L
        val spaced = probeLine("1 500 000", rialFa)
        assertTrue(
            "the space-grouped fixture no longer yields the amount as one whole run, so the weld is not exercised",
            ReceiptVisionScanner.transcriptionDigitRuns(spaced).contains("1500000"),
        )

        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(spaced, amount)),
            "a figure grouped with spaces was refused although the amount field parses that spelling",
        )
        assertEquals(amount, reading.amountRial)
        assertEquals("the line names Rial, and the reading says Rial", AmountUnit.Rial, reading.reportedUnit)
        assertTrue("the transcription was not handed back with the reading", reading.rawText.contains("1 500 000"))

        val spacedPersian = "$storeNameFa\\n$payableLabelFa: ${persianGrouped(amount, " ")} $rialFa"
        val persianReading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(spacedPersian, amount)),
            "a Persian figure grouped with spaces was refused",
        )
        assertEquals(amount, persianReading.amountRial)

        // The weld must not become a second way to feed the tenth arm: "150 000" on a Rial line is one
        // grouping fix away from looking like the amount's Toman spelling, and it is still refused.
        assertUnsupportedAmountIsRefused(
            answer(probeLine("150 000", rialFa), amount),
            amount,
            "a space-grouped Rial line at one tenth of the amount became a witness again",
        )

        val tomanReading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(probeLine("150 000", tomanFa), amount)),
            "a space-grouped Toman line stopped supporting the matching Rial amount",
        )
        assertEquals(amount, tomanReading.amountRial)
    }

    // -- (k) the grouping weld does not loosen containment (B-75 item 3's proof) ---------------------------

    /**
     * The proof the brief asks for before a space may count as a grouping separator: containment is
     * carried by EQUALITY with a whole run, and the weld only decides where a run begins and ends - it
     * fires on a strict thousands shape (1-3 digits, then one or more groups of one space and EXACTLY
     * three digits) and on nothing looser. So 1 150 000 becomes the one run `1150000`, which is neither
     * arm of 1,500,000; 15 000 000 becomes `15000000`; a card written in groups and a date written with
     * spaces fuse into no amount at all.
     *
     * Which assertion here is red before the delivery: the accepted one in the middle (a figure grouped
     * with spaces is not a witness until B-75 item 3 lands) and the date fixture (its only candidate is
     * the tenth arm on a Rial line, which is hole one). Every other refusal above and below already
     * holds today, which is the point: this case exists to turn red when the weld is loosened. Break
     * the weld into "drop every space" and the "1500 000" refusal reddens - two numbers printed side by
     * side fuse into the amount - while nothing else in the class notices.
     */
    @Test
    fun groupingSpacesWeldNoTwoNumbersIntoOneWitness() {
        val amount = 1_500_000L

        assertUnsupportedAmountIsRefused(
            answer(probeLine("1 150 000", rialFa), amount),
            amount,
            "a neighbour figure printed with spaces vouched for the amount",
        )
        assertUnsupportedAmountIsRefused(
            answer(probeLine("1500 000", rialFa), amount),
            amount,
            "two numbers separated by one space fused into the amount",
        )
        assertUnsupportedAmountIsRefused(
            answer(probeLine("15 000 000", rialFa), amount),
            amount,
            "a ten-times figure printed with spaces vouched for the amount",
        )
        val shownOnThePaper = recognised(
            ReceiptVisionScanner.parseModelJson(answer(probeLine("15 000 000", rialFa), 15_000_000L)),
            "the figure the transcription really shows was refused for being grouped with spaces",
        )
        assertEquals(15_000_000L, shownOnThePaper.amountRial)
        assertUnsupportedAmountIsRefused(
            answer("date: 1403 07 12 14 30\\n" + probeLine("150,000", rialFa), amount),
            amount,
            "a date printed with spaces became the amount's witness through the weld",
        )
        assertUnsupportedAmountIsRefused(
            answer("card: 6037 9918 1500 0021\\n" + probeLine("15,000,000", rialFa), amount),
            amount,
            "a card number written in groups vouched for the amount through the weld",
        )
    }

    // -- (l) the unit word's own states, which row B-75 named as untested --------------------------------

    /**
     * Row B-75's tail named two states of the beside-figure unit word with no fixture of their own: a
     * line that names NO unit, and a line that names BOTH. Both are here. The second is decided by
     * presence (B-80) rather than by which word sits closer, and that is a measurement, not a taste:
     * before the presence rule existed this exact fixture - the figure, then the Toman word, then a
     * Rial word in brackets - was ACCEPTED, because the helper answers the nearer token, so a line the
     * paper prices twice vouched for a claim ten times the figure printed on it.
     *
     * The last assertion keeps the rule from collapsing into "never trust a tenth of the amount": the
     * same digits on a line that prices them in Toman and says nothing about Rial still support the
     * matching Rial amount, which is the honest reading of a Toman slip.
     *
     * Deliberate break that reddens ONLY this case: drop the two presence tests in
     * [ReceiptVisionScanner.unitBesideRun] and let the helper answer the nearer word again. No other
     * fixture in this class puts both unit words on one line, so every other refusal stays green and
     * the red is attributable to this rule alone.
     */
    @Test
    fun aTenthRunIsRefusedWhenItsLineNamesNoUnitOrNamesBothWordsAndAcceptedWhenItNamesOnlyToman() {
        val amount = 1_500_000L
        val tenth = ReceiptVisionScanner.amountSupportFigures(amount)[1]

        val unitless = "SuperMarket\\namount payable: 150,000"
        assertTrue(
            "the fixture no longer prints one tenth of the amount as a whole run, so the state is not exercised",
            ReceiptVisionScanner.transcriptionDigitRuns(unitless).contains(tenth),
        )
        assertUnsupportedAmountIsRefused(
            answer(unitless, amount),
            amount,
            "a one-tenth run on a line that names no unit vouched for the ten-times figure",
        )

        val tomanThenRial = probeLine("150,000", "$tomanFa ($rialFa for the tax)")
        assertUnsupportedAmountIsRefused(
            answer(tomanThenRial, amount),
            amount,
            "a line printing both unit words was read as the nearer one and vouched for the ten-times figure",
        )

        // The same ambiguity with the figure printed PLAIN, no grouping mark: this is the shape
        // the presence rule alone decides, because on a grouped line the helper cannot place the
        // run at all and refuses for a different reason - see the class comment on B-80.
        val ungroupedBothWords = probeLine("150000", "$tomanFa ($rialFa for the tax)")
        assertTrue(
            "the plain fixture no longer holds the tenth arm as a whole run, so the presence rule is not exercised",
            ReceiptVisionScanner.transcriptionDigitRuns(ungroupedBothWords)
                .contains(ReceiptVisionScanner.amountSupportFigures(amount)[1]),
        )

        assertUnsupportedAmountIsRefused(
            answer(ungroupedBothWords, amount),
            amount,
            "a plain figure on a line printing both unit words was vouched for by the nearer one",
        )

        val rialThenToman = probeLine("150,000", "$rialFa ($tomanFa further along)")
        assertUnsupportedAmountIsRefused(
            answer(rialThenToman, amount),
            amount,
            "a line printing both unit words was read as the nearer one from the other side too",
        )

        val tomanOnly = recognised(
            ReceiptVisionScanner.parseModelJson(answer(probeLine("150,000", tomanFa), amount)),
            "a slip priced in Toman alone stopped supporting the Rial amount it is",
        )
        assertEquals(amount, tomanOnly.amountRial)
    }

    // Hole: the year sitting on the date line is a figure the slip never prices, so it cannot vouch for an amount.
    @Test
    fun amountIsTheYearsYearOnTheDateLineAndIsRefused() {
        assertUnsupportedAmountIsRefused(
            answer("SuperMarket\\ndate: 1403/07/12 14:30", 1403L, dateTime = "1403/07/12 14:30"),
            1403L,
            "the year on the date line vouched for the amount",
        )
    }

    // Hole: the year on the date line is ignored, so a real amount line beside it still carries its own figure.
    @Test
    fun theSameAmountIsStillAcceptedWhenARealAmountLineExists() {
        val slip = "SuperMarket\\ndate: 1403/07/12 14:30\\namount payable: 1,500,000 $rialFa"
        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer(slip, 1_500_000L, dateTime = "1403/07/12 14:30"),
            ),
            "the year beside a real amount line dragged that amount down with it",
        )
        assertEquals(1_500_000L, reading.amountRial)
    }

    // Hole: one group of a space-separated card number is not a printed amount, however much it matches.
    @Test
    fun oneGroupOfASpacedCardNumberDoesNotSupportTheAmount() {
        assertUnsupportedAmountIsRefused(
            answer("SuperMarket\\ncard: 6037 9918 1500 0021", 1500L),
            1500L,
            "one group of a space-separated card number vouched for the amount",
        )
    }

    // Hole: the last digits of a phone number are not a printed amount, and containment is not enough.
    @Test
    fun theTailOfAPhoneNumberDoesNotSupportTheAmount() {
        assertUnsupportedAmountIsRefused(
            answer("SuperMarket\\nphone: 021-88776655", 88_776_655L),
            88_776_655L,
            "the tail of a phone number vouched for the amount",
        )
    }

    // Hole: a tracking code that is not the run printed on the slip is reported as unverified, not waved through.
    @Test
    fun aTrackingCodeOneDigitShortOfTheSlipRunIsFlaggedUnverified() {
        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer(
                    "SuperMarket\\namount payable: 1,500,000 $rialFa\\nref: 1234567",
                    1_500_000L,
                    tracking = "123456",
                ),
            ),
            "a tracking code one digit short of the slip run stopped the whole reading",
        )
        assertTrue(
            "a tracking code that is not the run on the slip was accepted as verified",
            reading.unverifiedFields.contains("tracking_code"),
        )
    }

    // Hole: a store name read off a longer printed line is still on the slip, so nothing is flagged.
    @Test
    fun aStoreNameInsideALongerLineStaysUnflagged() {
        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(
                answer(
                    "SuperMarket\\namount payable: 1,500,000 $rialFa",
                    1_500_000L,
                    store = "Market",
                ),
            ),
            "a store name taken from the slip was refused outright",
        )
        assertFalse(
            "a store name that sits inside the printed line was flagged as unverified",
            reading.unverifiedFields.contains("store_name"),
        )
    }

    // Hole: a line may carry more than one figure and still be priced, so the refusal must ask the unit question first.
    @Test
    fun anAmountRepeatedInTomanOnTheSameLineIsStillSupported() {
        val slip = "SuperMarket\\n" + probeLine("1,500,000", rialFa) + " (150,000 $tomanFa)"
        val reading = recognised(
            ReceiptVisionScanner.parseModelJson(answer(slip, 1_500_000L)),
            "an amount printed twice on one unit-named line was refused",
        )
        assertEquals(1_500_000L, reading.amountRial)
    }

    // Hole: two figures on one line with no unit word are not a price - that is the shape the line-role rule exists for.
    @Test
    fun twoFiguresOnOneUnitlessLineDoNotSupportTheAmount() {
        assertUnsupportedAmountIsRefused(
            answer("SuperMarket\\ntotal: 1,500,000 discount: 200,000", 1_500_000L),
            1_500_000L,
            "a unitless line carrying two figures vouched for the amount through one of them",
        )
    }
}
