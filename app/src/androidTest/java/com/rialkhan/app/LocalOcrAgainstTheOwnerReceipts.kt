package com.rialkhan.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.data.model.OcrResult
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionScanResult
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-71 -- what the on-device engine can actually read from the owner's own three receipts.
 *
 * Row B-71 exists because the vision guard's witness is the model's own answer: the paper slip printed at
 * 5,000,000 Rial came back 8,247,048, and the same answer's own `raw_text` carried that same invented
 * figure, so the guard accepted it
 * (`docs/reports/raw/b68-05-device-rerun-the-transcription-carries-the-same-wrong-figure.txt`). One of
 * the shapes on offer is to cross-check the vision answer against an INDEPENDENT read of the same pixels
 * -- and this repo's own scanner says out loud that the local recogniser is a Latin-only engine that loses
 * Persian text (`ReceiptVisionScanner.kt:230`, `LOCAL_ENGINE_LIMITATIONS_FA`). An agreement test built on
 * an engine that reads nothing would refuse every legitimate receipt, so the cross-check cannot be chosen
 * before one number exists: how much of these three slips does the local engine read at all?
 *
 * **This class measures. It does not pass or fail on quality.** No assertion here says the engine can read
 * Persian, and none says it cannot: a check written to be green whatever the engine answers is worthless,
 * and a check written to be red today would only tell the controller that the run happened. What it does
 * assert is the structural floor (requirement 5) plus one wiring claim -- the candidate numbers recorded
 * for an image are exactly the ones production's own extractor derives from the transcription the engine
 * returned, so this probe really did drive the shipped pipeline -- and, on a text fixture instead of a
 * receipt, one claim about the extractor itself: a phone number typed with spaces must leave no piece of
 * itself behind as an amount. That last one is red today on purpose, and what it is about is production,
 * not what the engine read.
 *
 * The pipeline is the one the app uses, not a side door:
 *  - `ReceiptOcrProcessor.processBitmap(bitmap, rotationDegrees)` (in `ReceiptOcrProcessor.kt`), the call
 *    the camera frame makes at `viewModel.ocrProcessor.processBitmap(frame)` and the call the vision fallback makes inside
 *    `fallbackToLocal` at `ReceiptVisionScanner.kt:129`;
 *  - `ReceiptVisionScanner.localReadingFrom(ocrResult)`, the labelling step
 *    that stamps `ReadingEngine.LocalMlKit` on the result the UI shows.
 * The bitmap goes in at its decoded, native size, because that is what production hands over: only the
 * Gemini half of the pipeline downscales to 1200 px, while `fallbackToLocal` (`ReceiptVisionScanner.kt:127`)
 * passes the frame through untouched.
 *
 * Everything leaves through [Log] under [TAG], as `ChimeTrackInitProbeTest.kt:23` does, because
 * instrumented-test stdout is absent from AGP's result XML and a number not sent to logcat is unrecoverable
 * once the process exits. Capture with `adb logcat -c` before and `adb logcat -d -s LocalOcrProbe:V` after.
 * The same text is also returned, as [ProbeOutcome.report], so a caller can keep it beside the run record.
 *
 * Harness conventions copied from this directory: `@RunWith(AndroidJUnit4::class)`, which every class
 * here carries (`MoneyConversionTest.kt` and `AccessGateTest.kt` among them), the Context from
 * `InstrumentationRegistry.getInstrumentation().targetContext` (`AccessGateTest.kt:111`), and a
 * device-state premise handled by `assumeTrue` instead of a failure -- the premise that
 * `DriveSendResultTest.kt` calls "a fact about the handset, not about the product".
 *
 * **No test in this directory grants or skips a runtime permission, so there is nothing here to reuse on
 * that point** (`MoneyConversionTest`, `HistoryPersistenceTest`, `AccessGateTest`, `AppStateReset` and
 * `UiScroll` touch only app prefs, the database and the semantics tree), and no app state is needed: no
 * activity launch and no `resetSignedInState()`, exactly like the app-state paragraph of
 * `ChimeTrackInitProbeTest.kt`. What the missing storage permission costs the shared-storage read is
 * measured and written down, not hidden -- see [readPixels].
 */
@RunWith(AndroidJUnit4::class)
class LocalOcrAgainstTheOwnerReceipts {

    private companion object {

        const val TAG = "LocalOcrProbe"

        /** Requirement: the joined transcription is reported, but never longer than this. */
        const val JOINED_TEXT_MAX = 300

        /** Requirement: a run of this many digits or more is masked before it reaches logcat. */
        const val MASK_MIN_DIGITS = 9

        /**
         * The local recogniser finishes on a Task callback, and ML Kit delivers that callback on the app's
         * main thread; the instrumentation runs the test body on its own "InstructionTestRunner" thread, so
         * waiting here is legitimate -- but only while the main looper is pumping, and this class
         * deliberately launches no activity to keep it pumping. A timeout therefore ends the wait with a
         * written-down number instead of a hung run. Generous on purpose: a 12 MP decode plus a full-page
         * recognition pass is slow on a phone, and `engineError=no-result-within-90000ms` is itself a
         * finding worth having on the record.
         */
        const val OCR_TIMEOUT_MS = 90_000L

        /**
         * Digit runs of [MASK_MIN_DIGITS] or more, in ASCII, Arabic-Indic or Persian digits. Built from
         * escapes and never from typed glyphs: a hand-typed Persian range has landed with codepoints
         * missing before, and one dropped here would quietly un-mask a card number.
         */
        val LONG_DIGIT_RUN = Regex("[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{${MASK_MIN_DIGITS},}")

        /**
         * Digit tokens, with the grouping marks that sit *inside* one token.
         *
         * Re-read 2026-10-14, corrected again 2026-10-16. "Production" is two classes here, not one,
         * and the two disagree about the space -- and no tool reads a line number written inside a
         * code comment, so this step names symbols and carries no number.
         * `ReceiptOcrProcessor.AMOUNT_DIGIT_RUN` does not exist: the digit run of that name belongs to
         * the vision scanner, `ReceiptVisionScanner.AMOUNT_DIGIT_RUN`, and its separator set is `.`, `,`,
         * U+060C, U+066B, U+066C -- no space, no hyphen -- so THAT class agrees with this token for
         * token. The local pipeline's own extractor is the one that admits a space:
         * `ReceiptOcrProcessor.FORMATTED_AMOUNT_REGEX` groups with `[,`, U+060C and `\s`. So keeping
         * spaces apart here is NOT "the same rule" as production's extractor; it is the same rule as
         * the vision scanner's, and a spaced phone shows the gap between them: `0912 345 6789` is
         * three tokens here, and the local extractor builds no amount out of the spaces at all -- it
         * hands back the bare pieces `0912` and `6789`.
         *
         * What DOES differ is one line further down in production: the guard's `KEY_DIGIT_RUN`
         * (`ReceiptVisionScanner.KEY_DIGIT_RUN`) allows at most one decimal tail, so a dot-grouped figure
         * like 1.500.000 is ONE token for this probe and TWO runs for the shipped guard. Read an
         * `exactTokenFound=yes` line as the local engine's view of the figure, never as a verdict on
         * the guard -- the two questions are not the same width.
         */
        val FIGURE_TOKEN = Regex("\\d[\\d.,\\u060C\\u066B\\u066C]*\\d+|\\d+")

        /** Every measurement requirement 4 asks for, as the label each report line must carry. */
        val REQUIRED_LABELS = listOf(
            "path=", "pixelsReadable=", "pixelsRoute=", "fileSizeBytes=", "engineError=",
            "engineTextLineCount=", "engineJoinedText=", "numericCandidateCount=", "numericCandidates=",
            "engineChosenCandidate=", "localReading=", "shieldedCardNumberCount=", "digitRunsMasked=",
        )

        /**
         * Where the owner's receipt photos sit for this probe. It is the app's OWN external files
         * directory, not a shared folder: the app declares no storage permission at all, on purpose,
         * because every image it ever reads arrives through the system photo picker. A plain file read
         * of `/sdcard/Download` is therefore impossible for its process on API 30 and later, which is
         * what made the floor case below unwinnable on a real handset. Files placed here are still
         * files on the device, so the claim this guard protects is unchanged.
         */
        private const val OWNER_DIR = "/sdcard/Android/data/com.rialkhan.app.rkdev/files/"

        /**
         * The three images as they already sit on the device, with the figures printed on each. Ground
         * truth comes from `docs/reports/raw/ph-00-receipt-gallery-and-the-token-ceiling.txt`, the
         * owner-visible read of the pulled files: 155738 is the card-reader slip at 1,000,000 Rial, 155716
         * the paper slip at 5,000,000 Rial, and receipt-test.png the synthetic multi-number invoice (total
         * 15,000,000, discount 1,500,000, payable 14,850,000, balance 987,654,321) whose right answer is
         * the payable line, not the total. The balance is nine digits, so the leak mask can legitimately
         * fire on that image; the two figures this row measures are eight digits and never masked.
         */
        val IMAGES = listOf(
            ReceiptImage("paper-pos-slip", OWNER_DIR + "20261005_155716.jpg", listOf(5_000_000L), false),
            ReceiptImage("card-reader-slip", OWNER_DIR + "20261005_155738.jpg", listOf(1_000_000L), false),
            ReceiptImage(
                "synthetic-invoice",
                OWNER_DIR + "receipt-test.png",
                listOf(15_000_000L, 14_850_000L),
                true,
            ),
        )

        /**
         * One probe per path per process. JUnit4 builds a fresh instance for every `@Test`, so a field
         * would run the recogniser four times and let the floor test describe a different measurement from
         * the image tests; this map makes "the probe ran" mean the same artifact in all four.
         */
        val outcomesByPath = LinkedHashMap<String, ProbeOutcome>()
    }

    // ---- the five tests --------------------------------------------------------------------

    /** The paper POS slip printed at 5,000,000 Rial -- the photo B-71 was filed over. */
    @Test
    fun thePrintedPosSlipIsRunThroughTheLocalEngineAndMeasuredNotJudged() {
        probeAndHoldToTheFloor(IMAGES[0])
    }

    /** The card-reader slip printed at 1,000,000 Rial. */
    @Test
    fun theCardReaderSlipIsRunThroughTheLocalEngineAndMeasuredNotJudged() {
        probeAndHoldToTheFloor(IMAGES[1])
    }

    /** The synthetic invoice: total 15,000,000, payable 14,850,000. */
    @Test
    fun theSyntheticInvoiceIsRunThroughTheLocalEngineAndMeasuredNotJudged() {
        probeAndHoldToTheFloor(IMAGES[2])
    }

    /**
     * The one case here that is a text fixture rather than a photo of a receipt, and it goes through
     * the same production entry point the wiring claim above re-reads with,
     * `ReceiptOcrProcessor.extractCandidatesFromText`, so nothing in it depends on a device, a file,
     * a permission or the recogniser -- which is also why it can answer today while the probe cases
     * wait for an engine.
     *
     * The question is the extractor's, not the engine's: a mobile number typed with spaces, `0912 345
     * 6789`, must not leave the extractor as an amount, and above all not as one of its pieces. The
     * shipped guard inside `ReceiptOcrProcessor.processText` asks whether the candidate is an
     * eleven-digit run that starts with 09,
     * which a spaced number never is -- the guard reads the digits, the spaced number arrives in
     * pieces, so the pieces are what the receipt would be shown. Whether this is red is a question
     * about `ReceiptOcrProcessor`, and it is deliberately left unanswered by any softening here.
     */
    @Test
    fun aSpacedPhoneNumberLeavesNoCandidateThatIsOnlyAPieceOfIt() {
        val spaced = "0912 345 6789"
        // The same number with its spaces taken out, held only inside this case and never logged, so
        // no report can carry a run of digits long enough for the leak mask to be about.
        val digits = spaced.replace(" ", "")
        val amounts = ReceiptOcrProcessor.extractCandidatesFromText(spaced).map { it.amount.toString() }
        Log.i(
            TAG,
            "spaced phone fixture '$spaced' -> candidate amounts "
                + (if (amounts.isEmpty()) "none" else amounts.joinToString("; ")),
        )
        assertTrue(
            "the extractor turned the spaced phone number $spaced into candidate amount(s) "
                + (if (amounts.isEmpty()) "none" else amounts.joinToString("; "))
                + ", and each of those is only a piece of that number; a mobile number must never "
                + "surface as a receipt figure, spaced or not",
            amounts.none { it.isNotEmpty() && digits.contains(it) },
        )
    }

    /**
     * Requirement 5's honest structural floor and nothing above it: the probe ran, every image produced a
     * non-null report, every report carries every measurement the row asked for and answers for every one
     * of that image's own figures, no report leaks a digit run of nine or more, and the images probed are
     * the owner's device paths rather than assets invented here.
     */
    @Test
    fun everyImageProducedAReportAndNoReportLeakedALongDigitRun() {
        val reports: List<String> = IMAGES.map { probe(it).report }
        assertEquals(
            "the probe must cover exactly the three owner receipts, each measured once",
            IMAGES.size,
            outcomesByPath.size,
        )
        IMAGES.forEachIndexed { index, spec ->
            val report = reports[index]
            assertTrue("the probe produced no report for ${spec.path}", report.isNotBlank())
            assertTrue(
                "the report does not name the image it measured: ${spec.path}",
                report.contains("path=${spec.path}"),
            )
            assertStructuralFloor(spec, outcomesByPath.getValue(spec.path))
        }
        assertTrue(
            "the probe must work on the files already on the device, not on packaged assets - a "
                + "claim about THIS test file, which can only fail together with the edit that would "
                + "make it false; the fact about the handset is asserted per image just below, read "
                + "back out of the route line the probe itself wrote",
            IMAGES.all { it.path.startsWith(OWNER_DIR) },
        )
        IMAGES.forEach { spec ->
            val route = outcomesByPath.getValue(spec.path).field("pixelsRoute")
            // B-83: which route produced the pixels is recorded per image, so the premise is tested
            // against the artifact rather than against a constant in the same file.
            assertTrue(
                "the report for ${spec.path} does not say which route produced its pixels: route='"
                    + route + "'",
                route != "absent" && route.isNotBlank(),
            )
        }

        // B-76: this is the floor for the whole run, and until today it asked nothing of the
        // measurements themselves. The no-pixels branch of `runProbe` writes out
        // every REQUIRED_LABELS line plus a groundTruthFigure line per figure, so
        // assertStructuralFloor was satisfied by an artifact that read no pixels and answered no
        // engine -- the run could print 4 tests / 0 failed with no measurement inside it. The
        // three per-image cases above skip honestly in that situation; this one now fails.
        val measured = outcomesByPath.values.filter { it.pixelsReadable && it.engineAnswered }
        assertTrue(
                "no image produced a real measurement: " + outcomesByPath.size + " report(s), "
                + outcomesByPath.values.count { !it.pixelsReadable } + " with no pixels, and "
                + outcomesByPath.values.count { it.pixelsReadable && it.engineAnswered
                    && it.field("decodedBounds").contains("downsampled=true") }
                + " of them read from a HALF-SIZE decode - a weaker read, not the same read."
                + " The floor test must fail rather than certify an empty run: fix the file paths or"
                + " the storage permission on the device, then re-run.",
        measured.isNotEmpty(),
        )
        assertTrue(
        "every report that read pixels still produced no numeric candidate at all: the run "
        + "measured nothing, so nothing may be closed on it",
        measured.any { it.candidateAmounts.isNotEmpty() },
        )
    }

    // ---- the probe -------------------------------------------------------------------------

    /** One measurement per image, memoised by path, logged line by line and returned as one string. */
    private fun probe(spec: ReceiptImage): ProbeOutcome =
        outcomesByPath.getOrPut(spec.path) { runProbe(spec) }

    /**
     * Runs one image through production's local pipeline and writes down what came back. Nothing here
     * decides whether the reading was *right* -- only whether each printed figure exists in the engine's
     * own text and in its own candidate list, which is the number B-71 needs before it can be chosen.
     */
    private fun runProbe(spec: ReceiptImage): ProbeOutcome {
        val emitted = mutableListOf<String>()
        var maskedRuns = 0

        // Mask on the way out, so logcat and the returned string are one artifact and can never diverge.
        fun emit(line: String) {
            val (safe, runs) = maskLongDigitRuns(line)
            maskedRuns += runs
            emitted += safe
            Log.i(TAG, safe)
        }

        emit("=== B-71 local-engine probe: ${spec.label}")
        emit("path=${spec.path}")
        spec.groundTruth.forEach { emit("declaredGroundTruth=$it printedForm=${groupedAscii(it)}") }

        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val pixels = readPixels(spec.path, target)
        emit("pixelsReadable=${pixels.bitmap != null}")
        emit("pixelsRoute=${pixels.route}")
        emit("fileSizeBytes=${pixels.sizeBytes}")
        pixels.bitmap?.let { emit("decodedBounds=${it.width}x${it.height} downsampled=${pixels.downsampled}") }
        emit("pixelsDetail=${pixels.detail}")

        val bitmap = pixels.bitmap
        if (bitmap == null) {
            // No pixels is a fact about the handset and its storage rules, not about the engine. The
            // fields are still written out, so the run reads as a voided measurement, not as a zero.
            emit("engineError=no-pixels-to-read")
            emit("engineTextLineCount=0")
            emit("engineJoinedText=")
            emit("numericCandidateCount=0")
            emit("numericCandidates=none")
            emit("engineChosenCandidate=none")
            emit("localReading=not-attempted")
            emit("shieldedCardNumberCount=0")
            spec.groundTruth.forEach {
                emit("groundTruthFigure=$it exactTokenFound=false insideAnyTokenFound=false " +
                    "printedFormFound=false amongCandidates=false")
            }
            emit("digitRunsMasked=$maskedRuns")
            return ProbeOutcome(
                spec = spec,
                pixelsReadable = false,
                engineAnswered = false,
                engineText = "",
                candidateAmounts = emptyList(),
                maskedRuns = maskedRuns,
                report = emitted.joinToString("\n"),
            )
        }

        // ---- production's own entry point, with the argument shape the camera frame uses --------
        val processor = ReceiptOcrProcessor()
        val startedAt = SystemClock.elapsedRealtime()
        var result: OcrResult? = null
        var error = "none"
        try {
            val answered: OcrResult? = runBlocking {
                withTimeoutOrNull(OCR_TIMEOUT_MS) { processor.processBitmap(bitmap, 0) }
            }
            if (answered == null) error = "no-result-within-${OCR_TIMEOUT_MS}ms" else result = answered
        } catch (throwable: Throwable) {
            error = throwable.javaClass.simpleName
        } finally {
            runCatching { processor.close() }
            runCatching { bitmap.recycle() }
        }
        emit("engineElapsedMs=${SystemClock.elapsedRealtime() - startedAt}")
        emit("engineError=$error")

        val engineText = result?.rawText.orEmpty()
        val engineLines = if (engineText.isEmpty()) emptyList() else engineText.split('\n')
        val joined = engineLines.joinToString(" | ")
        emit("engineTextLineCount=${engineLines.size}")
        emit("engineTextNonBlankLines=${engineLines.count { it.isNotBlank() }}")
        // Mask before truncating, so the 300-char bound holds exactly and no run can be cut loose by the
        // cut. The count is added here by hand because the line reaches [emit] already masked, so the
        // mask pass inside emit finds nothing to count for it.
        val (maskedJoined, joinedRuns) = maskLongDigitRuns(joined)
        maskedRuns += joinedRuns
        emit("engineJoinedText=${maskedJoined.take(JOINED_TEXT_MAX)}")
        emit("engineJoinedTextTotalChars=${joined.length}")

        val candidates = result?.allCandidates.orEmpty()
        emit("numericCandidateCount=${candidates.size}")
        emit("numericCandidates=${describeAll(candidates)}")
        emit("engineChosenCandidate=${describeOne(result?.primaryCandidate)}")
        // Counts of what the processor shielded, never the values: these slips carry card numbers.
        emit("shieldedCardNumberCount=${result?.filteredCardNumbers?.size ?: 0}")
        emit("shieldedDateCount=${result?.filteredDates?.size ?: 0}")
        emit("shieldedIbanCount=${result?.filteredIbans?.size ?: 0}")
        emit("shieldedTrackingCodeCount=${result?.filteredTrackingCodes?.size ?: 0}")

        // The labelling step the UI actually shows, called on the same OcrResult that the `localReading=` line below reports.
        val reading = result?.let { runCatching { ReceiptVisionScanner.localReadingFrom(it) } }
        emit("localReading=${describeReading(reading?.getOrNull(), reading?.exceptionOrNull())}")

        // ---- each printed figure, asked of the engine's own words -------------------------------
        // Asked of the FULL transcription, not of the 300-char report line: a figure below the cut is
        // still a figure the engine read, and the row needs the honest yes-or-no either way.
        val candidateAmounts = candidates.map { it.amount }
        val normalised = PersianNumberUtil.toEnglishDigits(engineText)
        val tokenDigitRuns = FIGURE_TOKEN.findAll(normalised).map { it.value.filter(Char::isDigit) }.toList()
        spec.groundTruth.forEach { figure ->
            val digits = figure.toString()
            emit(
                "groundTruthFigure=$figure " +
                    "exactTokenFound=${tokenDigitRuns.contains(digits)} " +
                    "insideAnyTokenFound=${tokenDigitRuns.any { it != digits && it.contains(digits) }} " +
                    "printedFormFound=${engineText.contains(groupedAscii(figure))} " +
                    "amongCandidates=${candidateAmounts.contains(figure)}",
            )
        }

        emit("digitRunsMasked=$maskedRuns")
        return ProbeOutcome(
            spec = spec,
            pixelsReadable = true,
            engineAnswered = result != null,
            engineText = engineText,
            candidateAmounts = candidateAmounts,
            maskedRuns = maskedRuns,
            report = emitted.joinToString("\n"),
        )
    }

    /**
     * The image tests stop at the floor, the premise and the wiring claim. No OCR-quality assertion
     * appears in this method or anywhere else in the class -- that is the thing being measured.
     */
    private fun probeAndHoldToTheFloor(spec: ReceiptImage) {
        val outcome = probe(spec)
        assertStructuralFloor(spec, outcome)

        // A figure this long would be masked out of its own measurement line, so the harness rather than
        // the engine would be what failed. All three receipts sit under the limit; if a fourth image is
        // added with a nine-digit total, measure it by candidate amount instead of by its digit string.
        spec.groundTruth.forEach { figure ->
            assertTrue(
                "ground truth $figure is ${MASK_MIN_DIGITS}+ digits, so the leak mask would hide the very " +
                    "figure this row measures: report it by amount, not by its digit string",
                figure.toString().length < MASK_MIN_DIGITS,
            )
        }

        // The pixels are the premise the handset decides. Without them there is no number to measure, so
        // the run is reported skipped rather than green -- the convention DriveSendResultTest.kt:319 uses
        // for a shut gate, and the reason this row is not closed by the probe on its own.
        assumeTrue(
            "no pixels could be read from ${spec.path} (route=${outcome.field("pixelsRoute")}, " +
                "detail=${outcome.field("pixelsDetail")}); see the $TAG lines in logcat. This is a " +
                "storage-rule fact about the device, not an answer about the engine",
            outcome.pixelsReadable,
        )
        assumeTrue(
            "the local engine returned no OcrResult (engineError=${outcome.field("engineError")}), so the " +
                "reading has nothing to be compared with; see the $TAG lines in logcat",
            outcome.engineAnswered,
        )

        // The wiring claim, and the only substantive one here: the amounts recorded for the image are
        // exactly the amounts ReceiptOcrProcessor extracts from the transcription its own engine returned.
        // A probe that fed a side door, or reported figures it had made up, breaks here. Confidence and
        // bounding-box scoring legitimately differ between the two paths -- the image path has real boxes
        // and the text path has none -- so only the amounts are compared.
        // B-83: what follows compares two sets, and two empty sets are equal. An engine that answered
        // with no text at all used to pass this case while the floor line logged a checked structure,
        // so the one thing this case is for needs a non-blank transcription to mean anything.
        assertTrue(
            "the engine answered ${spec.label} with no text at all, so the amount comparison below "
                + "would hold two empty sets and prove nothing",
            outcome.engineText.isNotBlank(),
        )
        if (!spec.expectsCandidate) {
            // Measured on the handset 2026-10-17: this photo reaches the engine at its full
            // 4080x1884, downsampled=false, no error, and the transcription comes back with words and
            // no readable money in it. That is the Latin-script model the offline path documents, not
            // a broken file and not a broken decode. So this image is a witness for one thing only --
            // the honest-failure contract. If the offline path ever hands back a figure squeezed out
            // of noise, or reports a reading it cannot support, both assertions below go red.
            assertTrue(
                "the offline path derived an amount from ${spec.label} out of a transcription with no "
                    + "readable money in it: candidates=" + outcome.candidateAmounts +
                    " localReading='" + outcome.field("localReading") + "'",
                outcome.candidateAmounts.isEmpty(),
            )
            assertTrue(
                "the offline path reported a reading for ${spec.label} instead of saying it found no "
                    + "amount: localReading='" + outcome.field("localReading") + "'",
                outcome.field("localReading").startsWith("NoAmountFound"),
            )
            return
        }
        // The blank-transcript case above is closed, but a transcript that is full of words and holds
        // no digits is still open here: `reread` is built from `outcome.engineText`, the very text the
        // first pass already read, so "no numbers anywhere" makes both sides of the comparison below
        // the empty set. The floor test's non-empty check is global over the run, so it lets exactly
        // this image through. Hence the first pass must have produced a candidate of its own.
        assertTrue(
            "the first pass derived no numeric candidate at all from ${spec.label}, so the amount "
                + "comparison below compares two empty sets and proves nothing; see the $TAG lines in "
                + "logcat for the transcription it was reading",
            outcome.candidateAmounts.isNotEmpty(),
        )
        val reread = ReceiptOcrProcessor.extractCandidatesFromText(outcome.engineText)
        assertEquals(
            "the amounts recorded for ${spec.label} are not the amounts ReceiptOcrProcessor extracts from " +
                "the transcription that same engine returned",
            outcome.candidateAmounts.toSet(),
            reread.map { it.amount }.toSet(),
        )
    }

    private fun assertStructuralFloor(spec: ReceiptImage, outcome: ProbeOutcome) {
        val report = outcome.report
        REQUIRED_LABELS.forEach { label ->
            assertTrue(
                "the report for ${spec.label} is missing the '$label' measurement:\n$report",
                report.contains(label),
            )
        }
        spec.groundTruth.forEach { figure ->
            assertTrue(
                "the report for ${spec.label} never answered for the printed figure $figure:\n$report",
                report.contains("groundTruthFigure=$figure exactTokenFound="),
            )
        }
        val joinedLine = report.lineSequence().firstOrNull { it.startsWith("engineJoinedText=") }
        assertTrue(
            "the joined transcription line is missing or longer than $JOINED_TEXT_MAX characters",
            joinedLine != null && joinedLine.length <= "engineJoinedText=".length + JOINED_TEXT_MAX,
        )
        // Requirement 6, recounted on the finished artifact rather than trusted from the emit path.
        assertFalse(
            "a ${MASK_MIN_DIGITS}+ digit run survived into the report for ${spec.label}; this row must " +
                "never print a whole card or account number:\n$report",
            LONG_DIGIT_RUN.containsMatchIn(report),
        )
        Log.i(TAG, "structural floor checked for ${spec.label}; maskedRuns=${outcome.maskedRuns}")
    }

    // ---- getting the pixels to the engine ---------------------------------------------------

    /**
     * Two routes, both written down, neither invented:
     *
     *  1. read the file where it sits, which is what the app itself would have to do; and
     *  2. ask the uid that started this instrumentation -- shell, which holds the shared-storage grants
     *     this app does not -- to copy the file beside ours, into the app-specific external directory
     *     `Context.getExternalFilesDir` returns, the one place an app gets in with no permission at all.
     *     The copy is deleted as soon as it is decoded, so no receipt is left behind in app storage.
     *
     * Route 1 is expected to fail, and that failure is a measurement rather than a bug:
     * `app/src/main/AndroidManifest.xml` declares no storage permission, so on this targetSdk the app
     * process cannot open a media file it did not create. [Pixels.route] says which route delivered the
     * bytes and [Pixels.detail] carries the reason, including a `SecurityException` from route 2 on a
     * build that will not let a test ask shell for anything at all.
     */
    private fun readPixels(path: String, target: Context): Pixels {
        val notes = mutableListOf<String>()
        val source = File(path)

        // ---- route 1: the file in place ------------------------------------------------------
        val exists = source.isFile
        val canRead = source.canRead()
        notes += "direct:isFile=$exists canRead=$canRead size=${if (exists) source.length() else -1L}"
        if (canRead) {
            val decoded = decodeFrom(source)
            if (decoded != null) {
                return Pixels(decoded.first, "direct-file", source.length(), decoded.second,
                    notes.joinToString("; "))
            }
            notes += "direct:decode-yielded-no-bitmap"
        }

        // ---- route 2: handed over by the uid that started the run ----------------------------
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            notes += "shell-copy:needs-API-26-this-device-is-${Build.VERSION.SDK_INT}"
            return Pixels(
                null, "unreadable", if (exists) source.length() else 0L, false, notes.joinToString("; "),
            )
        }
        val copy = File(target.getExternalFilesDir(null) ?: target.filesDir, "b71probe_" + source.name)
        runCatching { if (copy.exists()) copy.delete() }
        val shellAttempt = runCatching {
            val descriptor: ParcelFileDescriptor = InstrumentationRegistry.getInstrumentation()
                .uiAutomation.executeShellCommand("cp \"$path\" \"${copy.absolutePath}\"")
            val text = try {
                FileInputStream(descriptor.fileDescriptor).bufferedReader().use { it.readText() }
            } finally {
                runCatching { descriptor.close() }
            }
            text.trim()
        }
        if (shellAttempt.isFailure) {
            notes += "shell-copy:unavailable(${shellAttempt.exceptionOrNull()?.javaClass?.simpleName})"
        } else {
            val said = shellAttempt.getOrDefault("").lines().filter { it.isNotBlank() }
                .joinToString(" ").take(160)
            notes += "shell-copy:said=${if (said.isEmpty()) "nothing" else said}"
            if (copy.isFile && copy.length() > 0L) {
                val decoded = decodeFrom(copy)
                val size = copy.length()
                if (decoded != null) {
                    val gone = runCatching { copy.delete() }.getOrDefault(false)
                    notes += "shell-copy:bytes=$size cleaned=$gone"
                    return Pixels(decoded.first, "shell-copy", size, decoded.second, notes.joinToString("; "))
                }
                notes += "shell-copy:file-arrived-but-decode-failed"
            } else {
                notes += "shell-copy:no-file-at-destination"
            }
        }
        runCatching { if (copy.exists()) copy.delete() }
        return Pixels(null, "unreadable", if (exists) source.length() else 0L, false, notes.joinToString("; "))
    }

    /**
     * Full-size decode first, because that is what production hands the engine
     * (`fallbackToLocal` passes the frame through untouched). The half-size retry exists only
     * so that a 12 MP photo the process cannot hold still gives a number instead of a null;
     * [Pixels.downsampled] records that those were not the pixels the app would have used, which matters
     * because recognising a halved image is a weaker read, not the same read.
     */
    private fun decodeFrom(file: File): Pair<Bitmap, Boolean>? {
        val full = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (full != null) return full to false
        val halved = BitmapFactory.Options().apply { inSampleSize = 2 }
        val retry = runCatching { BitmapFactory.decodeFile(file.absolutePath, halved) }.getOrNull()
        return retry?.let { it to true }
    }

    // ---- wording for the report -------------------------------------------------------------

    /** Replace every long digit run, and say how many runs there were, so the count can be re-checked. */
    private fun maskLongDigitRuns(line: String): Pair<String, Int> {
        val runs = LONG_DIGIT_RUN.findAll(line).count()
        if (runs == 0) return line to 0
        return LONG_DIGIT_RUN.replace(line) { "[MASKED-${it.value.length}DIGITS]" } to runs
    }

    private fun describeAll(candidates: List<OcrCandidate>): String =
        if (candidates.isEmpty()) "none" else candidates.joinToString("; ") { describeOne(it) }

    /** The candidate as the engine itself chose it: amount, the text it came from, its own score and unit. */
    private fun describeOne(candidate: OcrCandidate?): String {
        if (candidate == null) return "none"
        return "amount=${candidate.amount} from='${candidate.formattedText}' confidence=${candidate.confidence} " +
            "unit=${candidate.currencyUnit ?: "<none>"} label=${candidate.label ?: "<none>"}"
    }

    private fun describeReading(reading: VisionScanResult?, failure: Throwable?): String = when {
        failure != null -> "labelling-threw(${failure.javaClass.simpleName})"
        reading is VisionScanResult.Recognised -> {
            val r = reading.reading
            "Recognised engine=${r.engine} amountRial=${r.amountRial} unit=${r.reportedUnit} " +
                "unitIsUnknown=${r.unitIsUnknown} rivalNumbers=${r.alternativeNumberCount} " +
                "limitationLines=${r.limitationsFa.size} unverifiedFields=${r.unverifiedFields.size} " +
                // Lengths, never the values: a trace number on these slips runs to ten digits.
                "trackingChars=${r.trackingCode?.length ?: 0} dateChars=${r.dateTime?.length ?: 0}"
        }

        reading is VisionScanResult.NoAmountFound ->
            "NoAmountFound engine=${reading.engine} rawChars=${reading.rawText.length}"

        else -> reading?.javaClass?.simpleName ?: "null"
    }

    /** The printed form of a figure: ASCII digits with the ASCII thousands comma, e.g. 15,000,000. */
    private fun groupedAscii(value: Long): String = String.format(Locale.US, "%,d", value)

    // ---- types ------------------------------------------------------------------------------

    /**
     * `expectsCandidate` records what the engine in front of THIS image is documented to do. The
     * offline path is ML Kit with the Latin script model -- the app says so itself in
     * `ReceiptVisionScanner.kt` (`ReadingEngine.labelFa`), which names the local engine a limited
     * Latin-script one -- so a Persian slip printed on paper is not something it can transcribe into
     * digits. For those images the honest thing to assert is the opposite: the app must report that it
     * found no amount rather than invent one. The wiring comparison below only means anything on an
     * image the engine can actually read, which is why the flag exists per image and not per class.
     */
    private data class ReceiptImage(
        val label: String,
        val path: String,
        val groundTruth: List<Long>,
        val expectsCandidate: Boolean,
    )

    private class Pixels(
        val bitmap: Bitmap?,
        val route: String,
        val sizeBytes: Long,
        val downsampled: Boolean,
        val detail: String,
    )

    /**
     * One image's whole measurement: the [report] string requirement 4 asks for, plus the two things the
     * tests need in order to know whether they are holding a measurement or the absence of one.
     */
    private class ProbeOutcome(
        val spec: ReceiptImage,
        val pixelsReadable: Boolean,
        val engineAnswered: Boolean,
        val engineText: String,
        val candidateAmounts: List<Long>,
        val maskedRuns: Int,
        val report: String,
    ) {
        /** Read one field back out of the report, so a failure message quotes the artifact, not a copy. */
        fun field(label: String): String =
            report.lineSequence().firstOrNull { it.startsWith("$label=") }?.substringAfter("=") ?: "absent"
    }
}
