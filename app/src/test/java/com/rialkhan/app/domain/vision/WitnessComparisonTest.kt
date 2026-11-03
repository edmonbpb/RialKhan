package com.rialkhan.app.domain.vision

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S-05 — the dual-witness engine, held on a bare JVM.
 *
 * [ReceiptVisionScanner.compareWitnesses] and [ReceiptVisionScanner.parseSecondWitnessAmount] are
 * pure and runnable here; the second `generateResponse` call inside `scanEncoded` and the threshold
 * constant are read off the production source the way
 * [com.rialkhan.app.ui.ClipboardAndScreenCaptureGuardTest] reads its wiring — module dir and repo
 * root both tried, throw when neither resolves, comments dropped so prose can never satisfy a check.
 *
 * The two deliberate breaks: (a) if `compareWitnesses` ever starts returning Agree unconditionally,
 * `aTenTimesErrorBetweenWitnessesIsNeverAgreement` and `equalFiguresAreAgreement` split apart;
 * (b) if the second call disappears from `scanEncoded`,
 * `scanEncodedStillMakesTheSecondWitnessCall` goes red.
 */
class WitnessComparisonTest {

    // ---- pure comparison ---------------------------------------------------

    @Test
    fun equalFiguresAreAgreement() {
        assertEquals(
            WitnessVerdict.Agree,
            ReceiptVisionScanner.compareWitnesses(1_500_000L, 1_500_000L),
        )
        assertEquals(
            WitnessVerdict.Agree,
            ReceiptVisionScanner.compareWitnesses(0L, 0L),
        )
    }

    @Test
    fun aTenTimesErrorBetweenWitnessesIsNeverAgreement() {
        // The acceptance case: the classic Toman/Rial ten-times slip must land on Disagree.
        assertEquals(
            WitnessVerdict.Disagree,
            ReceiptVisionScanner.compareWitnesses(1_500_000L, 15_000_000L),
        )
        // And so must every other non-equal pair, including off-by-one.
        assertEquals(
            WitnessVerdict.Disagree,
            ReceiptVisionScanner.compareWitnesses(1_500_000L, 1_500_001L),
        )
    }

    // ---- threshold constant --------------------------------------------------

    @Test
    fun theManualConfirmThresholdIsFiftyMillionRial() {
        assertEquals(50_000_000L, ReceiptVisionScanner.MANUAL_CONFIRM_THRESHOLD_RIAL)
    }

    // ---- witness-2 answer shapes ----------------------------------------------

    @Test
    fun theSecondWitnessAcceptsABareJsonNumber() {
        assertEquals(1_500_000L, ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":1500000}"""))
    }

    @Test
    fun theSecondWitnessAcceptsQuotedDigits() {
        assertEquals(980_000L, ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":"980000"}"""))
    }

    @Test
    fun theSecondWitnessAnsweringNullMeansNoSecondWitness() {
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":null}"""))
    }

    @Test
    fun theSecondWitnessGarbageMeansNoSecondWitness() {
        // Fences around a good answer still parse (the existing stripper runs first) …
        assertEquals(
            150_000L,
            ReceiptVisionScanner.parseSecondWitnessAmount("```json\n{\"amount\":150000}\n```"),
        )
        // … but prose, an empty object, a non-digit string, zero and a negative all refuse.
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("مبلغ روی رسید ۱۵۰٬۰۰۰ ریال است"))
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("""{}"""))
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":"۱۵۰٬۰۰۰ ریال"}"""))
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":0}"""))
        assertNull(ReceiptVisionScanner.parseSecondWitnessAmount("""{"amount":-5}"""))
    }

    // ---- source-reading guards (the two deliberate breaks) ---------------------

    @Test
    fun scanEncodedStillMakesTheSecondWitnessCall() {
        val scanner = sourceOf("domain/vision/ReceiptVisionScanner.kt")
        val body = bodyOf(scanner, "suspend fun scanEncoded(")

        // Witness 2 goes through the SAME generateResponse entry point the contract names, with the
        // SAME image — a second endpoint or a different payload is not the plan's witness.
        val first = body.indexOf("prompt = RECEIPT_VISION_PROMPT_FA")
        val second = body.indexOf("scanSecondWitness(")
        assertTrue(
            "witness 1 is no longer asked inside scanEncoded, so nothing below can be judged",
            first >= 0,
        )
        assertTrue(
            "S-05 broke: the second witness call is gone from scanEncoded — a receipt would be shown " +
                "as certain on one reading again",
            second >= 0,
        )
        assertTrue(
            "the second witness must be asked only after witness 1 answered",
            first < second,
        )
        // The helper that carries the second call must itself call generateResponse with the
        // second prompt, and must be gated on witness 1 being Recognised — so the quota rule
        // "never a second call on a failed frame" is the same statement.
        val helper = bodyOf(scanner, "private suspend fun scanSecondWitness(")
        assertTrue(
            "the second witness no longer calls generateResponse",
            helper.contains("geminiClient.generateResponse("),
        )
        assertTrue(
            "the second witness is not asked with its own prompt",
            helper.contains("prompt = SECOND_WITNESS_PROMPT_FA"),
        )
        assertEquals(
            "exactly one place may gate the second call on witness 1 succeeding",
            1,
            countOf(codeOnly(scanner), "firstWitness is VisionScanResult.Recognised"),
        )
    }

    @Test
    fun aSecondWitnessThatFailsNeverFailsTheScan() {
        val scanner = sourceOf("domain/vision/ReceiptVisionScanner.kt")
        val helper = bodyOf(scanner, "private suspend fun scanSecondWitness(")

        // A network/refusal answer is folded to "no second witness", not propagated as an Error.
        assertTrue(
            "a failed second call must be read as null (no witness), not thrown through",
            helper.contains("is GeminiResult.Error -> null"),
        )
        // The reading survives as Recognised with the silence limitation attached.
        val limitation = ReceiptVisionScanner.SECOND_WITNESS_SILENT_LIMITATION_FA
        assertTrue(
            "the silent-second-witness limitation line is gone, so a single-witness reading would " +
                "not say so",
            limitation.isNotBlank(),
        )
        assertTrue(
            "the limitation must be appended to limitationsFa, not stored anywhere else",
            helper.contains("limitationsFa = reading.limitationsFa + SECOND_WITNESS_SILENT_LIMITATION_FA"),
        )
    }

    // ---- helpers (mirrors of ClipboardAndScreenCaptureGuardTest) ----------------

    private fun bodyOf(source: File, signature: String): String {
        val code = source.readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match " +
                "could be judged instead of the intended one",
            1,
            countOf(code, signature),
        )
        val open = code.indexOf('{', code.indexOf(signature))
        var cursor = open
        var depth = 0
        var closed = false
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') {
                depth++
            } else if (char == '}') {
                depth--
                if (depth == 0) {
                    closed = true
                    break
                }
            }
            cursor++
        }
        assertTrue("the body of $signature never closes, so this slice would judge nothing", closed)
        return code.substring(open + 1, cursor).lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    private fun countOf(haystack: String, needle: String): Int =
        if (haystack.isEmpty() || needle.isEmpty()) 0 else haystack.split(needle).size - 1

    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }
}
