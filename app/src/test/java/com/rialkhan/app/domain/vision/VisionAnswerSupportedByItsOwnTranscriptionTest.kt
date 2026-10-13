package com.rialkhan.app.domain.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * All seven cases pour a JSON answer into that one seam on a bare JVM: no Android, no Robolectric, no
 * Bitmap, no network, no Gradle from this side.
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
 *
 * Every Persian string this file compares against is written as codepoint escapes so the file stays
 * pure ASCII, as the contract requires. The escapes were sliced from the strings already on disk -
 * the receipt prompt in `ReceiptVisionScanner.kt`, the unit words in `ReceiptOcrProcessor.kt`, the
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
}
