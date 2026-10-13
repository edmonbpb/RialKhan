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
 * All four cases pour a JSON answer into that one seam on a bare JVM: no Android, no Robolectric, no
 * Bitmap, no network, no Gradle from this side.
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

    // -- (a) an amount its own transcription does not carry ----------------------------------------

    /**
     * The defect, as measured. The transcription says 5,000,000 Rial, the answer claims 1,247,468
     * Rial, and that claim is refused - with a sentence that says which number went unsupported, not
     * a blank and not the generic format complaint. The second half of the case is what keeps the
     * rule from being "refuse everything": hand the same transcription its own figure and the reading
     * is accepted with that figure intact.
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
}
