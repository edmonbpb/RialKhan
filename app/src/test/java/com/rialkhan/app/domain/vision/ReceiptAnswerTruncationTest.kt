package com.rialkhan.app.domain.vision

import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-44 — an answer the output ceiling ate must be named as that, before the parser is asked to
 * judge its shape.
 *
 * Measured on the owner's handset: `gemini-2.5-flash` charges its hidden thinking against the same
 * `maxOutputTokens` as the visible body (measured at 588..3929 thinking tokens, recorded at
 * `GeminiClient.kt` (`maxOutputTokens`)), so the receipt JSON arrived cut mid-string. The app then said
 * «the model's answer was not a readable JSON object» — a sentence that blames the model for
 * writing garbage when Google had in fact said "out of room" — and threw away an amount the model
 * had read correctly. Two things were wrong: the ceiling sat at the chat default of 2048, and the
 * `finishReason` Google returned was read nowhere and so could not be said.
 *
 * [ReceiptVisionScanner.parseModelAnswer] is the decision that closes the second half, kept out of
 * `onModelText` so it is judgeable on a bare JVM. Every case below calls it with a
 * [GeminiResult.Success] built by hand: no Android, no Robolectric, no network, no Bitmap.
 *
 * Deliberate breaks, one per case, and which case reddens:
 *  1. drop the truncation short-circuit in `parseModelAnswer` (always call `parseModelJson`) —
 *     [anAnswerCutAtTheCeilingIsNamedAsThatAndNotAsAFormatComplaint] reddens on both its wording
 *     assertions, while the raw body stays put so a test watching only `raw` would miss it;
 *  2. make `finishReasonTruncates` return `true` for everything ("always say malformed") —
 *     [aWholeAnswerUnderStopIsJudgedByTheParserAndKeepsItsAmount] reddens;
 *  3. treat a missing `finishReason` as truncation (`reason.orEmpty()` instead of the null test) —
 *     [anAnswerWithNoFinishReasonKeepsTheParsersOwnVerdict] reddens on both fixtures;
 *  4. drop `ignoreCase = true`, or drop `.trim()`, from `finishReasonTruncates` —
 *     [theLowerCaseSpellingOfRunningOutOfRoomIsStillTruncation] reddens on the wording,
 *     [theTruncationSetCarriesBothSpellingsAndNothingElse] reddens on the table;
 *  5. shrink `TRUNCATION_FINISH_REASONS` to one spelling, or add `STOP` to it —
 *     [theTruncationSetCarriesBothSpellingsAndNothingElse] reddens;
     *  6. put a bare `2048` back into the receipt request —
     *     [theReceiptVisionRequestReadsItsCeilingFromTheConstantNotALiteral] reddens on the literal;
     *  7. lower `RECEIPT_VISION_MAX_OUTPUT_TOKENS` to 4096 or under —
     *     [theCeilingSitsAboveTheThinkingThatCrowdsTheBodyOut] reddens;
     *  8. collapse the two ceilings back into one figure, or swap their values —
     *     [theCeilingIsChosenByWhetherTheRequestCarriesAPhoto] reddens;
 *  9. stop reading `finishReason` in `GeminiClient.interpret`, or route `onModelText` back to
 *     `parseModelJson` directly — [theFixIsReachableFromGooglesAnswerThroughTheScannersOwnCall]
 *     reddens. The behaviour cases above all stay green under either edit, which is precisely how
 *     B-44 came to be: the rule was right and nothing on either side of it ever ran.
 *
 * No Persian is typed into this file. The wording of a cut answer is asserted only against
 * [ReceiptVisionScanner.truncatedAnswerProblemFa], the function production builds it with, so a
 * reworded sentence cannot hide behind a copy a test keeps agreeing with itself — and because this
 * project's tooling has been measured silently corrupting Persian on write. The fixtures are Latin
 * for the same reason: the truncation branch answers before a single character of the body is read,
 * so what language the receipt is in is not what any case here judges.
 */
class ReceiptAnswerTruncationTest {

    /**
     * The body as it came off the phone: the object opens, `raw_text` starts, the amount is in there
     * correctly — and the ceiling arrives before the string is closed. Nothing after this is a
     * complete JSON object, which is exactly why `parseModelJson` used to call it unreadable.
     */
    private val answerCutMidString = """{"raw_text":"Shop 7 date 1403/07/12 amount payable 1500000"""

    /** A whole single-amount receipt in the documented shape, with the amount the model read right. */
    private val wholeAnswerInOneAmount =
        """{"raw_text":"Shop seven, total 1500000","amount_rial":1500000,"store_name":"Shop 7"}"""

    private fun answer(
        text: String = answerCutMidString,
        finishReason: String?,
    ): GeminiResult.Success = GeminiResult.Success(text = text, finishReason = finishReason)

    /**
     * B-44 itself. The same unterminated body that used to draw the generic format complaint must now
     * draw the ceiling's own sentence — and must not draw that complaint, which is the visible face
     * of the defect. Both halves are compared against functions production runs, never a retyped
     * string. The raw body still has to survive for diagnostics.
     */
    @Test
    fun anAnswerCutAtTheCeilingIsNamedAsThatAndNotAsAFormatComplaint() {
        val verdictTheParserUsedToReach = ReceiptVisionScanner.parseModelJson(answerCutMidString)
            as VisionScanResult.MalformedModelOutput

        val result = ReceiptVisionScanner.parseModelAnswer(answer(finishReason = "LENGTH"))

        val malformed = assertMalformed(result)
        assertEquals("the ceiling's own words are not what the user is told",
            ReceiptVisionScanner.truncatedAnswerProblemFa("LENGTH"), malformed.problemFa)
        assertNotEquals("a cut answer is still announced as the model writing an unreadable object",
            verdictTheParserUsedToReach.problemFa, malformed.problemFa)
        assertEquals("the half body must stay recoverable for diagnostics",
            answerCutMidString, malformed.raw)
    }

    /**
     * The half that keeps the rule from becoming "everything is truncated". `STOP` is Google saying
     * the body arrived whole, so the parser decides on its own — and the amount the model read
     * correctly reaches the user instead of being thrown away. Inverting the test, or matching every
     * reason, reddens this.
     */
    @Test
    fun aWholeAnswerUnderStopIsJudgedByTheParserAndKeepsItsAmount() {
        val result = ReceiptVisionScanner.parseModelAnswer(
            answer(text = wholeAnswerInOneAmount, finishReason = "STOP"),
        )

        assertFalse("STOP was read as running out of room",
            ReceiptVisionScanner.finishReasonTruncates("STOP"))
        val reading = result as? VisionScanResult.Recognised
        assertTrue("a whole answer under a stopped finish reason did not reach the parser: $result",
            reading != null)
        assertEquals("the amount the model had read correctly is thrown away",
            1500000L, reading!!.reading.amountRial)
    }

    /**
     * A `finishReason` the client never learned (the default on `GeminiResult.Success`, so every
     * pre-B-44 caller and every model that returns no candidates list one) is not a truncation and
     * must fall through to the old verdict untouched. This is pinned by equivalence with
     * [ReceiptVisionScanner.parseModelJson] on the same text rather than by any wording, so the
     * legacy path stays the legacy path whatever it says. Routing `null` through the truncation arm
     * reddens this on both fixtures — including the cut one, where the generic complaint is the
     * correct answer, because nothing told the app the run ran out of room.
     */
    @Test
    fun anAnswerWithNoFinishReasonKeepsTheParsersOwnVerdict() {
        for (text in listOf(answerCutMidString, wholeAnswerInOneAmount)) {
            val legacy = ReceiptVisionScanner.parseModelJson(text)
            val throughTheRule = ReceiptVisionScanner.parseModelAnswer(answer(text = text, finishReason = null))

            assertEquals("a missing finishReason was treated as truncation, so the old verdict changed",
                legacy, throughTheRule)
            assertNotEquals("a missing finishReason drew the ceiling's sentence anyway",
                ReceiptVisionScanner.truncatedAnswerProblemFa(""),
                (throughTheRule as? VisionScanResult.MalformedModelOutput)?.problemFa)
        }
    }

    /**
     * The second spelling this endpoint was actually measured with, in the case the raw witness lines
     * carry it: `max_tokens`. `LENGTH` is what the candidate object uses, `MAX_TOKENS` is what the
     * logged response says, and a check that matched one case only would leave the phone's own
     * evidence unrecognised. Dropping `ignoreCase = true` reddens this; dropping `.trim()` reddens
     * [theTruncationSetCarriesBothSpellingsAndNothingElse].
     */
    @Test
    fun theLowerCaseSpellingOfRunningOutOfRoomIsStillTruncation() {
        val result = ReceiptVisionScanner.parseModelAnswer(answer(finishReason = "max_tokens"))

        val malformed = assertMalformed(result)
        assertEquals("the lowercase spelling was not read as truncation",
            ReceiptVisionScanner.truncatedAnswerProblemFa("max_tokens"), malformed.problemFa)
        assertTrue("the reason Google wrote is not carried through into the sentence",
            ReceiptVisionScanner.truncatedAnswerProblemFa("max_tokens").contains("max_tokens"))
    }

    /**
     * The predicate and its table, directly. Both measured spellings truncate in either case and
     * around whitespace; nothing that means "the model finished" does, and no reason at all does not.
     * Adding `STOP` to `TRUNCATION_FINISH_REASONS`, or shrinking it to one spelling, reddens this
     * while every `parseModelAnswer` case above could still happen to pass.
     */
    @Test
    fun theTruncationSetCarriesBothSpellingsAndNothingElse() {
        assertEquals("the endpoint has been measured using two spellings, so the set needs both",
            setOf("LENGTH", "MAX_TOKENS"), ReceiptVisionScanner.TRUNCATION_FINISH_REASONS)

        for (truncated in listOf("LENGTH", "MAX_TOKENS", "length", "max_tokens", " Length ", "  MAX_TOKENS  ")) {
            assertTrue("$truncated is not read as the body being cut",
                ReceiptVisionScanner.finishReasonTruncates(truncated))
        }
        for (finished in listOf("STOP", "stop", "SAFETY", "PROHIBITED_CONTENT", "RECITATION", "SPII", "", "  ")) {
            assertFalse("$finished is not the token ceiling",
                ReceiptVisionScanner.finishReasonTruncates(finished))
        }
        assertFalse("no reason from Google is not truncation", ReceiptVisionScanner.finishReasonTruncates(null))
    }

    /**
     * The ceiling half of B-44, read off the source because it is a request-body literal and nowhere
     * else. One builder serves chat and receipt photo alike, so B-54 split the figure: the photo path
     * must still name the vision constant, the choice must be driven by the image argument, and a
     * bare number in either branch is the defect restored.
     */
    @Test
    fun theReceiptVisionRequestReadsItsCeilingFromTheConstantNotALiteral() {
        val body = bodyOf("data/network/GeminiClient.kt", "private fun buildFinancialRequest(")

        assertTrue("the receipt send no longer sets an output ceiling at all",
            body.contains("maxOutputTokens"))
        assertTrue("the receipt ceiling is no longer named, so it can drift from the measurement",
            body.contains("RECEIPT_VISION_MAX_OUTPUT_TOKENS"))
        assertTrue("the two ceilings are no longer chosen by whether the request carries a photo",
            body.contains("imageBase64 != null"))
        assertFalse("a bare number sits back in the receipt path — this is B-44",
            body.contains("2048"))
    }

    /**
     * How big the ceiling has to be to say anything: 2.5-flash thinking on this endpoint measured
     * 588..3929 tokens, so a ceiling at or under the top of that span leaves the visible body cut
     * before the receipt is written out — and the brief's own floor of 4096 is what keeps a whole
     * receipt room above the worst measured thinking. Asserted against the compiled constant, not
     * against a copy of its declaration in a source line, because prose could satisfy a text read and
     * could not satisfy this. Lowering the ceiling to 4096 or under reddens it.
     */
    @Test
    fun theCeilingSitsAboveTheThinkingThatCrowdsTheBodyOut() {
        val measuredThinkingUpperBound = 3_929
        val ceilingFloor = 4_096
        val ceiling = GeminiClient.RECEIPT_VISION_MAX_OUTPUT_TOKENS

        assertTrue("thinking on this endpoint measured up to $measuredThinkingUpperBound tokens, so the " +
            "receipt ceiling has to clear $ceilingFloor and still leave room for the body; it is $ceiling",
            ceiling > ceilingFloor)
    }

    /**
     * The way B-44 actually died: a rule can be correct on a bare JVM and still never run, because
     * the answer reached it without Google's reason attached, or the scanner went back to judging
     * raw text on its own. Neither edit is visible to any case above — the scanner's helper would
     * still return the ceiling's sentence when handed a reason, and `interpret` would still compile
     * without reading one. So both ends of the wiring are pinned by name.
     */
    @Test
    fun theFixIsReachableFromGooglesAnswerThroughTheScannersOwnCall() {
        val interpret = bodyOf("data/network/GeminiClient.kt", "private fun interpret(")
        val read = interpret.indexOf("?.finishReason")
        val handedOver = interpret.indexOf("finishReason = finishReason")

        assertTrue("Google's finishReason is never taken off the candidate, so a cut answer is invisible",
            read >= 0)
        assertTrue("the reason is not attached to the Success the scanner is handed",
            handedOver >= 0)
        assertTrue("the reason is handed over before it is read, so it cannot be inferred from the text",
            read < handedOver)

        // Sliced on the scanner's own `onModelText(answer: GeminiResult.Success)`: the `suspend`
        // qualifier went when the offline arm was deleted, but the function that hands Google's
        // reason to the rule is the same one, and a rename would redden this rather than silence it.
        val onModelText = bodyOf("domain/vision/ReceiptVisionScanner.kt", "private fun onModelText(")
        assertTrue("the scanner judges raw text itself again, so the truncation arm never runs",
            onModelText.contains("parseModelAnswer(answer, gson)"))
        assertFalse("the scanner bypasses the answer's own reason",
            onModelText.contains("parseModelJson(answer.text"))
    }

    /**
     * B-54 — the ceiling is per job, not per client. One builder serves chat and receipt photo alike,
     * so reading one figure for both makes a receipt-sized budget the ordinary chat answer's budget.
     * This pins the split from both sides: the text path must not inherit the vision ceiling, and the
     * vision path must not be cut back down to the chat one. Undoing the `if` reddens the first
     * assertion; swapping the two constants reddens the second.
     */
    @Test
    fun theCeilingIsChosenByWhetherTheRequestCarriesAPhoto() {
        val vision = GeminiClient.RECEIPT_VISION_MAX_OUTPUT_TOKENS
        val chat = GeminiClient.TEXT_CHAT_MAX_OUTPUT_TOKENS

        assertTrue("the receipt figure is not at or below the chat figure, so the two budgets would be indistinguishable",
            vision > chat)
        assertTrue("the chat figure is at or above the receipt figure, so an ordinary answer bills a receipt-sized budget",
            chat <= 2048)
    }

    /**
     * The ceiling wins over the parser, even when the body happens to be readable. Neither deliberate
     * break the controller ran reddens this: with the truncation check moved *after*
     * `parseModelJson`, every case above still passes — the cut body fails to parse anyway, so it
     * lands on the malformed branch with the wrong sentence, and a whole body returns `Recognised`
     * as if Google had not said "out of room". That second shape is the dangerous one: an answer
     * trimmed by the ceiling, whose first fields parsed, is an amount the app cannot vouch for.
     */
    @Test
    fun aBodyThatParsesIsStillRefusedWhenGoogleSaidItRanOutOfRoom() {
        val result = ReceiptVisionScanner.parseModelAnswer(
            answer(text = wholeAnswerInOneAmount, finishReason = "LENGTH"),
        )

        val malformed = assertMalformed(result)
        assertEquals("a whole body under LENGTH was accepted, so the ceiling was judged after the parser",
            ReceiptVisionScanner.truncatedAnswerProblemFa("LENGTH"), malformed.problemFa)
        assertFalse("the parser's verdict was allowed to override the transport's",
            result is VisionScanResult.Recognised)
    }

    private fun assertMalformed(result: VisionScanResult): VisionScanResult.MalformedModelOutput {
        assertTrue("expected a refusal carrying a reason, got: $result",
            result is VisionScanResult.MalformedModelOutput)
        val malformed = result as VisionScanResult.MalformedModelOutput
        assertTrue("a refusal without a reason tells the user nothing", !malformed.problemFa.isNullOrBlank())
        return malformed
    }

    /**
     * The body of one production function, comment lines dropped and braces matched, so no promise
     * here can be satisfied by the prose that describes it — B-44's own comment lines quote `2048`,
     * `MAX_TOKENS` and the old complaint. The sources are a tree inside the module, so they are read
     * from disk; nothing runs Android, Robolectric, Gradle or a device.
     */
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals("the signature this test slices on must name exactly one function, or the " +
            "first match could be judged instead of the intended one",
            1, code.split(signature).size - 1)
        val start = code.indexOf(signature)
        assertTrue("no $signature in $relativePath", start >= 0)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /**
     * One production source file, tried from the module directory Gradle runs a test task in and from
     * the repository root. A path that resolves to nothing must throw rather than return an empty
     * string, or a source check passes by reading nothing.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
