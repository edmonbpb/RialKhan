package com.rialkhan.app.ui.screens

import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.VisionScanResult
import com.rialkhan.app.ui.components.NoticeTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * R2.3 — which failure card a `NoAmountFound` gets is decided by the obstacle field being present as
 * DATA beside the sentence, never by sniffing keywords out of [VisionScanResult.NoAmountFound.detailFa].
 *
 * The defect this pins: `MainViewModel` builds a `NoAmountFound` whose detailFa is
 * "the vision engine did not run: …" for ANY exception thrown inside the pipeline, and the offline
 * engine builds one whose detailFa is its own "found no amount" sentence. Both are complaints about
 * the app or about a plain miss, not about the picture — yet both used to land on the photo-quality
 * card, telling the owner his camera was bad when the code crashed. That guess is gone; the card is
 * chosen by `environmentalObstacleFa != null` alone.
 *
 * The Persian here is never typed by hand (this host corrupts it silently): every sentence is sliced
 * out of the production source that owns it — the two headers and the advice line from `ScanScreen.kt`,
 * the crash prefix from `MainViewModel.kt`, the offline miss from `ReceiptVisionScanner.kt` — and its
 * codepoints are checked, so a mangled read fails instead of judging a broken needle. The behaviour
 * itself is the witness: [failureFa] is really called, and it must pick the right one of two headers
 * that are proven to be different strings.
 */
class ScanObstacleCardTest {

    // ================================================================
    // The obstacle present: the photo-quality card, that sentence, the advice.
    // ================================================================
    @Test
    fun anObstacleInDataPutsThePhotoQualityHeaderOnScreen() {
        // Stands in for the Persian sentence the model writes into `environmental_obstacle`. It is
        // deliberately ASCII: the card must carry the model's words through, not re-recognise them.
        val obstacleFromTheModel = "MODEL-REPORTED-GLARE-OVER-THE-AMOUNT"
        val card = obstacleCard(obstacleFromTheModel)

        assertEquals(lowQualityHeader, card.headerFa)
        assertNotEquals("the photo-quality card and the plain miss must not be the same sentence",
            noAmountHeader, card.headerFa)
        assertEquals("the model's own sentence must reach the user untouched",
            obstacleFromTheModel, card.messageFa)
        assertEquals(NoticeTone.Blocked, card.tone)
        assertNull("a bad picture has no shortcut, only another shot", card.actionFa)
    }

    @Test
    fun anObstacleCardCarriesTheRetakeAdviceAsItsDetail() {
        val card = obstacleCard("MODEL-REPORTED-BLUR")
        val detail = checkNotNull(card.detailFa) { "the obstacle card must show the advice line" }

        assertEquals(lowQualityDetail, detail)
        // The advice is the tail of that sentence: the words that tell the owner to shoot again. They
        // must sit in the detail, never in place of the model's own report of what blocked it.
        val retakeWords = lowQualityDetail.split(' ').takeLast(3).joinToString(" ")
        assertTrue("the sliced advice ends in $retakeWords — codepoints ${retakeWords.map { it.code }}",
            retakeWords.isNotBlank() && detail.takeLast(retakeWords.length) == retakeWords)
        assertPersianProse(retakeWords, "retake advice")
        assertTrue("the advice must not crowd out the model's sentence",
            card.messageFa != retakeWords && !card.messageFa!!.contains(retakeWords))
    }

    // ================================================================
    // No obstacle: a crash and an offline miss both keep the plain header.
    // ================================================================
    @Test
    fun aCrashIsNotRenderedAsAComplaintAboutThePhoto() {
        // Exactly what MainViewModel.onVisionImage builds for any exception: crash prefix + the
        // exception's own text, with the obstacle field left at its default null.
        val crashSentence = crashPrefix + "java.lang.IllegalStateException: resolver returned nothing"
        val card = VisionScanResult.NoAmountFound(
            engine = ReadingEngine.GeminiVision,
            detailFa = crashSentence,
        ).failureFa().require("a NoAmountFound always produces a card")

        assertEquals(noAmountHeader, card.headerFa)
        assertNotEquals("a crash must not steal the photo-quality header",
            lowQualityHeader, card.headerFa)
        assertEquals("the crash reason itself must stay on screen", crashSentence, card.messageFa)
        assertNull("no advice about pictures may be added to a crash", card.detailFa)
        assertEquals(NoticeTone.Blocked, card.tone)
    }

    @Test
    fun theOfflineEnginesOwnMissKeepsThePlainHeader() {
        val offlineSentence = VisionScanResult.NoAmountFound(
            engine = ReadingEngine.LocalMlKit,
            detailFa = offlineMissSentence,
        ).failureFa().require("a NoAmountFound always produces a card")

        assertEquals(noAmountHeader, offlineSentence.headerFa)
        assertNotEquals("an offline miss must not be read as a photo complaint",
            lowQualityHeader, offlineSentence.headerFa)
        assertEquals(offlineMissSentence, offlineSentence.messageFa)
        assertNull(offlineSentence.detailFa)
    }

    // ================================================================
    // The two headers are two different sentences, or the tests above prove nothing.
    // ================================================================
    @Test
    fun theTwoFailureHeadersAreDistinctPersianSentences() {
        assertPersianProse(lowQualityHeader, "photo-quality header")
        assertPersianProse(noAmountHeader, "plain no-amount header")
        assertPersianProse(lowQualityDetail, "photo-quality advice")
        assertPersianProse(crashPrefix, "crash prefix")
        assertPersianProse(offlineMissSentence, "offline miss sentence")
        assertNotEquals(lowQualityHeader.codepoints(), noAmountHeader.codepoints())
    }

    private fun obstacleCard(obstacle: String): ScanFailureFa = VisionScanResult.NoAmountFound(
        engine = ReadingEngine.GeminiVision,
        detailFa = obstacle,
        environmentalObstacleFa = obstacle,
    ).failureFa().require("an obstacle result always produces a card")

    private companion object {
        val scanSource = textOf("ui/screens/ScanScreen.kt")
        val viewModelSource = textOf("ui/viewmodel/MainViewModel.kt")
        val scannerSource = textOf("domain/vision/ReceiptVisionScanner.kt")

        val lowQualityHeader = quotedAfter(scanSource, scanSource.startAfter(
            "private const val LowQualityImageHeaderFa = ", "ui/screens/ScanScreen.kt"))
        val noAmountHeader = quotedAfter(scanSource, scanSource.startAfter(
            "private const val NoAmountHeaderFa = ", "ui/screens/ScanScreen.kt"))
        val lowQualityDetail = quotedAfter(scanSource, scanSource.startAfter(
            "private const val LowQualityImageDetailFa =", "ui/screens/ScanScreen.kt"))
        val crashPrefix = quotedAfter(viewModelSource, viewModelSource.startAfter(
            "detailFa = ", "ui/viewmodel/MainViewModel.kt"))
        val offlineMissSentence = quotedAfter(scannerSource, scannerSource.startAfter(
            "fun localReadingFrom(ocrResult: OcrResult)", "domain/vision/ReceiptVisionScanner.kt"))
    }
}

/** One single-quoted literal, taken from the source that owns it rather than typed into a test. */
private fun quotedAfter(source: String, from: Int): String {
    val open = source.indexOf('"', from)
    assertTrue("no quoted literal after offset $from", open >= 0)
    val close = source.indexOf('"', open + 1)
    assertTrue("the quoted literal at offset $open is never closed", close > open)
    return source.substring(open + 1, close)
}

/**
 * Where the literal begins, after proving the anchor names exactly one place — otherwise the first
 * match could be sliced and judged instead of the sentence this test is about.
 */
private fun String.startAfter(anchor: String, path: String): Int {
    val hits = split(anchor).size - 1
    assertEquals("the anchor [$anchor] must appear exactly once in $path", 1, hits)
    return indexOf(anchor) + anchor.length
}

private fun textOf(relativePath: String): String {
    val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
    val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
    val found = when {
        fromModule.isFile -> fromModule
        fromRoot.isFile -> fromRoot
        else -> throw IllegalStateException(
            "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                "pass by reading nothing",
        )
    }
    // Explicit UTF-8: the default codec on this host is cp1252, which decodes Persian prose into
    // Latin-1 junk that would then be sliced as a needle and judged.
    return found.readText(Charsets.UTF_8)
}

/** A needle read out of a source file is only usable if its codepoints really are Persian. */
private fun assertPersianProse(needle: String, label: String) {
    assertTrue("the $label needle came back blank", needle.isNotBlank())
    assertTrue("the $label needle carries Latin letters, so the source was not read as UTF-8",
        needle.none { it in 'a'..'z' || it in 'A'..'Z' })
    val foreign = needle.filter { !it.isPersianScriptOrPunctuation() }
    assertTrue("the $label needle holds codepoints outside the Persian block: " +
        foreign.map { it.code }, foreign.isEmpty())
}

private fun Char.isPersianScriptOrPunctuation(): Boolean =
    code in 0x0600..0x06FF || code == 0x0020 || code == 0x002E || code == 0x003A || code == 0x200C

private fun String.codepoints(): List<Int> = map { it.code }

private fun <T> T?.require(what: String): T = this ?: throw AssertionError("$what, got null")
