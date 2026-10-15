package com.rialkhan.app.ui.screens

import com.rialkhan.app.ui.components.receiptCameraFrameHeightDp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-38 — the scan tab's half of "one press, no scroll, the message is visible".
 *
 * The row measured the tab as being built below the fold: on a 1080x1920 screen every result banner
 * of [ScanScreen], and both buttons after it, were painted under the bottom bar, so a press left the
 * screen looking untouched until the owner scrolled (`docs/reports/raw/ldp-03-outcome-before-scroll.png`
 * against `ldp-04-outcome-after-scroll.png`). The landed change answers that by *placement*: the busy
 * strips, the outcome and its save button are now composed above the camera frame, inside the same
 * single scrolled column, so the answer starts under the header instead of under the viewfinder.
 *
 * Why not the anchor mechanism this repository already owns? It cannot answer this screen.
 * `anchoredScrollOffset(current, shift, maxValue)` hands back `current` untouched while the user is at
 * the top — its own KDoc in ScrollAnchor.kt calls that refusal the point of the T-26 row, not an
 * aside — and a shutter press always happens at the top. A shift therefore moves nobody who never
 * moved. So here the banners travel and the scroll stays exactly where it is.
 *
 * What this file proves, and what it does not:
 *  - the four wiring cases read production source, the established pattern on this host, where
 *    Robolectric resolves no android-all jar (ScrollAnchorTest.kt:13) and a Column cannot be painted;
 *  - the fold cases run [noticeIsAboveFold] for real, over heights the production files publish: the
 *    camera frame from [receiptCameraFrameHeightDp], the spacing tokens and the gallery card's own
 *    minimum touch target from Dimens.kt, the banner's line height and padding from UiKit.kt;
 *  - NOT proven by any of them is that a real handset showed the words. Every figure here is a floor:
 *    the rendered height of the header text is not computable on the JVM, so it is missing from both
 *    stacks and cancels in the difference, and no report in docs/reports holds the density of the
 *    1080x1920 screen the row measured — without it that screen's viewport cannot be named in dp. The
 *    sweep therefore states the *band* in which the old order hid the answer and the new one shows
 *    it; which handsets fall inside the band is the measurement this row still owes.
 *
 * Breaks that redden this, one production line each:
 *  - delete the line `.verticalScroll(rememberScrollState())` in ScanScreen.kt: the scroll container
 *    disappears, [theAnswerIsComposedBeforeTheViewfinderInsideTheScrolledColumn] cannot find its
 *    needle and goes red — the same break that reddened BackupResultNoticeIsInsideScrolledContentTest
 *    for the backup tab, on the other half of this row;
 *  - move the line `visionResult?.let { result ->` (with its block) back down under the gallery
 *    `GlassCard`: the outcome needle lands after the camera frame needle and the same test goes red
 *    while everything still compiles;
 *  - move the single line `if (visionResult == null) IdleScanCard()` up above `ReceiptCameraPreview(`:
 *    [theIdleHintStaysBelowTheViewfinderSoTheCaptureRowStaysReachable] goes red, which is the trade
 *    this fix deliberately did not make;
 *  - move the single line `if (isVisionScanning) BusyStrip(BusyVisionReadingFa)` back down:
 *    [theStripThatSaysTheScreenIsReadingTravelsWithTheAnswer] goes red;
 *  - in ScrollAnchor.kt, drop the notice from the sum — `blocksAboveDp.sum() <= viewportHeightDp` —
 *    and [theFoldRuleCountsTheNoticeItselfAndStopsAtTheFold] plus the sweep both go red, because a
 *    stack that ends exactly at the fold leaves the whole notice under it.
 */
class ScanResultNoticeIsAboveFoldTest {

    // ================================================================
    // The wiring: where the answer is composed, and what stays out of its way.
    // ================================================================

    @Test
    fun theAnswerIsComposedBeforeTheViewfinderInsideTheScrolledColumn() {
        val lines = trimmedLines(SCAN_SCREEN)
        val scroll = onlyLine(lines, SCROLL_OPEN, SCAN_SCREEN)
        val outcome = onlyLine(lines, OUTCOME_OPEN, SCAN_SCREEN)
        val camera = onlyLine(lines, CAMERA_OPEN, SCAN_SCREEN)

        assertTrue(
            "the scan outcome is no longer inside vertically scrollable content: the one $SCROLL_OPEN " +
                "in this file is at line ${scroll + 1}, the outcome opens at line ${outcome + 1}, so " +
                "no scroll could ever carry the banner to the user either",
            scroll < outcome,
        )
        assertTrue(
            "B-38 is back: the outcome opens at line ${outcome + 1}, after the ${frameHeightDp()}dp " +
                "camera frame at line ${camera + 1}, so on a short screen the title, the frame and " +
                "the gallery card fill the first screen and the banner lands below them",
            outcome < camera,
        )
    }

    @Test
    fun theIdleHintStaysBelowTheViewfinderSoTheCaptureRowStaysReachable() {
        val lines = trimmedLines(SCAN_SCREEN)
        val camera = onlyLine(lines, CAMERA_OPEN, SCAN_SCREEN)
        val idle = onlyLine(lines, IDLE_CARD_OPEN, SCAN_SCREEN)

        assertTrue(
            "the idle hint moved above the camera frame (hint line ${idle + 1}, frame line " +
                "${camera + 1}). It is not the answer to a press, and hoisting it pushes the " +
                "${frameHeightDp()}dp frame — and the capture row inside it — down by the hint's own " +
                "height on exactly the short screens this row measured: an off-fold answer traded for " +
                "an off-fold button",
            idle > camera,
        )
    }

    @Test
    fun theStripThatSaysTheScreenIsReadingTravelsWithTheAnswer() {
        val lines = trimmedLines(SCAN_SCREEN)
        val camera = onlyLine(lines, CAMERA_OPEN, SCAN_SCREEN)
        val busy = onlyLine(lines, BUSY_VISION_OPEN, SCAN_SCREEN)

        assertTrue(
            "the reading strip went back below the camera frame (strip line ${busy + 1}, frame line " +
                "${camera + 1}): between the press and the answer it is the only thing that changes, " +
                "and below the fold the row's complaint — a press that shows no change — still holds",
            busy < camera,
        )
    }

    @Test
    fun theAnswerThatTravellingIsTheOutcomeOfThisPress() {
        // Without this the ordering cases only prove that *something* sits above the frame: the block
        // could have been swapped for a static card while the real result went back under the fold.
        val lines = trimmedLines(SCAN_SCREEN)

        onlyLine(lines, OUTCOME_RESULT_ARG, SCAN_SCREEN)
        onlyLine(lines, FAILURE_BANNER, SCAN_SCREEN)
        onlyLine(lines, VISION_OUTCOME_DECL, SCAN_SCREEN)
    }

    // ================================================================
    // The save gate: two reasons refuse a figure, not one.
    // ================================================================

    @Test
    fun theSaveButtonStaysLockedWhileEitherReasonHolds() {
        val gate = saveEnabledExpression()

        assertTrue(
            "the save button's enabled expression no longer asks whether the unit is undecided, so a " +
                "reading whose unit nobody named became savable again; the expression reads: $gate",
            gate.contains("unitNeedsAChoice"),
        )
        assertTrue(
            "the save button's enabled expression does not ask whether the figure came from a refused " +
                "cloud answer: that figure is the local engine's fallback, and saving it writes a " +
                "number the cloud engine never stood behind into history, where it is read aloud " +
                "later. The expression reads: $gate",
            gate.contains("cameFromARefusedReading"),
        )
    }

    @Test
    fun theSaveClickRefusesBothReasonsAndNotOnlyTheUnit() {
        val guard = saveClickGuard()

        assertTrue(
            "the save click's early return no longer refuses an undecided unit: $guard",
            guard.contains("unitNeedsAChoice"),
        )
        assertTrue(
            "the save click's early return no longer refuses a figure that came from a refused cloud " +
                "answer, so the button still swallows the press while doing nothing and the user is " +
                "left with a lit button and no row: $guard",
            guard.contains("cameFromARefusedReading"),
        )
    }

    @Test
    fun theRefusalLockIsOffUntilARefusalActuallyFillsTheFigure() {
        val declaration = scanHeadlineDeclaration()

        assertTrue(
            "ScanHeadline no longer carries a cameFromARefusedReading flag, so neither the button nor " +
                "the click has a second reason to read; the declaration reads: $declaration",
            declaration.contains("cameFromARefusedReading"),
        )
        assertTrue(
            "the refusal lock no longer defaults to false, so a plain local reading \u2014 one the " +
                "user typed or the on-device engine read with its unit named \u2014 would inherit the " +
                "cloud refusal and become unsavable: $declaration",
            Regex("""val\s+cameFromARefusedReading\s*:\s*Boolean\s*=\s*false""").containsMatchIn(declaration),
        )
    }

    @Test
    fun onlyAFallbackAfterARefusalRaisesTheLock() {
        val rule = refusalRule()

        assertTrue(
            "the refusal rule no longer names the refused cloud answer as the thing it keys on, so it " +
                "can no longer be told apart from an offline scan that never reached the cloud at all: " +
                rule,
            rule.contains("VisionScanResult.MalformedModelOutput"),
        )
        assertTrue(
            "the refusal rule still folds a VisionUnavailable result into a refusal, so a scan that " +
                "was merely offline loses its save button on the local engine's own number: $rule",
            !rule.contains("VisionScanResult.VisionUnavailable"),
        )
        assertTrue(
            "the refusal rule no longer requires that something was actually read \u2014 the local " +
                "fallback's number has to be the one on screen before the figure is a refusal: $rule",
            rule.contains("reportedReading() != null"),
        )

        // Both branches, counted by regex and read branch by branch: a picked figure after a refusal is
        // the same refused reading wearing another number, and leaving that branch on the class default
        // is how a ten-times error walks into history wearing a savable button.
        val builder = buildScanHeadlineBody()
        val open = builder.indexOf(PICKED_BRANCH_OPEN)
        val plain = builder.indexOf(PLAIN_BRANCH_OPEN)
        val end = builder.indexOf("else -> null")
        assertTrue(
            "buildScanHeadline no longer carries its two headline branches where this guard expects " +
                "them (picked candidate at $open, plain reading at $plain, tail at $end), so the branch " +
                "count below would be judging the wrong code: $builder",
            open >= 0 && plain > open && end > plain,
        )
        val branches = listOf(
            "picked-candidate" to builder.substring(open, plain),
            "plain-reading" to builder.substring(plain, end),
        )
        val settings = Regex("""cameFromARefusedReading\s*=""")
            .findAll(builder)
            .map {
                builder.substring(it.range.last, builder.indexOf('\n', it.range.last).coerceAtLeast(0)).trim()
            }
            .toList()
        assertEquals(
            "the refusal lock must be raised in BOTH headline branches \u2014 the plain reading branch and " +
                "the branch that builds a figure the user picked from the rival list after a refusal \u2014 " +
                "so a tapped number cannot be saved while the reading it came from cannot; found " +
                "${settings.size} assignments for ${branches.size} branches: $settings",
            branches.size,
            settings.size,
        )
        for ((name, branch) in branches) {
            assertTrue(
                "the $name branch builds a figure without reading the refusal flag off the scan result, " +
                    "so the number it shows is savable however the cloud answered: $branch",
                Regex("""cameFromARefusedReading\s*=[^\n]*headlineCameFromARefusal""").containsMatchIn(branch),
            )
        }
    }

    /**
     * The control arm of the case above, written on its own so the widening cannot hide behind it: the
     * reason a fallback exists offline is that the cloud was never reached, not that it refused. Lock
     * that figure and the owner loses a readable receipt they just photographed. Asserted against the
     * rule, never against a line, so a reformat cannot make it pass by moving the text elsewhere.
     */
    @Test
    fun anOfflineScanWithALocalFallbackStaysSavable() {
        val rule = refusalRule()

        assertTrue(
            "the refusal rule no longer keys on the malformed cloud answer, so nothing in it says an " +
                "offline VisionUnavailable result with a local fallback was spared: $rule",
            rule.contains("VisionScanResult.MalformedModelOutput"),
        )
        assertTrue(
            "the refusal rule still treats VisionUnavailable as a refusal, so an offline scan that fell " +
                "back locally is locked even though no cloud answer was ever refused: $rule",
            !rule.contains("VisionScanResult.VisionUnavailable"),
        )
        assertTrue(
            "the refusal rule no longer asks whether the local fallback actually produced a figure, so " +
                "an offline scan with nothing to save would be locked as if it were a refusal: $rule",
            rule.contains("reportedReading() != null"),
        )
    }

    // ================================================================
    // The fold rule, by height — the register's "measure by layout height, not by one device".
    // ================================================================

    @Test
    fun theFoldRuleCountsTheNoticeItselfAndStopsAtTheFold() {
        val stack = listOf(10, 20)

        // The stack ends exactly at the fold: the notice of any height at all is still under it.
        assertFalse(noticeIsAboveFold(stack, noticeHeightDp = 41, viewportHeightDp = 30))
        // One dp more of viewport and the whole notice fits: the boundary belongs to "in view".
        assertTrue(noticeIsAboveFold(stack, noticeHeightDp = 41, viewportHeightDp = 71))
        assertFalse(noticeIsAboveFold(stack, noticeHeightDp = 41, viewportHeightDp = 70))
        // Nothing above it: the notice starts at the top edge, so its own height alone decides.
        assertTrue(noticeIsAboveFold(emptyList(), noticeHeightDp = 41, viewportHeightDp = 41))
        assertFalse(noticeIsAboveFold(emptyList(), noticeHeightDp = 42, viewportHeightDp = 41))
    }

    @Test
    fun hoistingTheAnswerOffTheCameraFrameBuysBackTheWholeFrameAndTheGalleryCard() {
        val noticeDp = noticeFloorDp(lines = 1)
        val oldNeeds = oldOrderStack().sum() + noticeDp
        val newNeeds = newOrderStack().sum() + noticeDp
        val boughtBack = frameHeightDp() + dpIn(SPACE_OBJECT, "Large") + galleryMinDp() +
            dpIn(SPACE_OBJECT, "X2L")

        assertEquals(
            "the hoist should buy back exactly the camera frame, the gap under it, the gallery card's " +
                "own minimum height and the gap above the outcome",
            boughtBack,
            oldNeeds - newNeeds,
        )
        assertTrue(
            "an empty band proves nothing: old $oldNeeds must exceed new $newNeeds",
            oldNeeds > newNeeds,
        )

        // The decisive sweep: every viewport height in that band is a screen on which the old order
        // built the answer below the fold and the new one puts it on the first screen. Which real
        // handsets have a dp viewport inside the band is the device measurement this row still owes.
        for (viewport in newNeeds until oldNeeds) {
            assertTrue(
                "the new order should fit a ${viewport}dp viewport, needing $newNeeds",
                noticeIsAboveFold(newOrderStack(), noticeDp, viewport),
            )
            assertFalse(
                "the old order should still be under a ${viewport}dp viewport, needing $oldNeeds",
                noticeIsAboveFold(oldOrderStack(), noticeDp, viewport),
            )
        }
    }

    @Test
    fun aViewportNoTallerThanTheFrameTheBannerStoodOnNeverShowedTheOldOrder() {
        // Device-free, and the honest reading of the register's measurement: the frame is the block
        // the old order made the banner stand on, so any screen whose whole visible height is no more
        // than that frame could not have shown the banner. Three lines of Persian, at the default
        // font scale, is the height a failure header actually reaches in a 320dp-wide column.
        val frameDp = frameHeightDp()
        val noticeDp = noticeFloorDp(lines = 3)

        assertFalse(
            "a ${frameDp}dp viewport (one camera frame tall) should not have shown the old order's " +
                "banner, which needed ${oldOrderStack().sum() + noticeDp}dp",
            noticeIsAboveFold(oldOrderStack(), noticeDp, frameDp),
        )
        assertTrue(
            "the same viewport should show the answer where it is now composed, needing only " +
                "${newOrderStack().sum() + noticeDp}dp",
            noticeIsAboveFold(newOrderStack(), noticeDp, frameDp),
        )
    }

    // ================================================================
    // Helpers — every height comes from a production file, so no figure in here is a guess about a
    // device. Single lines only: this working tree keeps several files with CRLF endings that
    // File.readText() does not translate, so a needle across a line break would fail for a reason
    // that has nothing to do with the code.
    // ================================================================

    /**
     * RULE C — kept here rather than in ScrollAnchor.kt on purpose. The fix places the answer above the
     * viewfinder, so no production path ever asks this question, and a production function that only a test
     * calls is the pattern this register has had to take back twice: the measured-but-unreachable branch
     * recorded in row B-59, and the unmounted panel that cost row B-60 a whole deletion. The verdict the row
     * demands is "out of view decided by layout height, not by one handset", and that verdict is arithmetic,
     * so the arithmetic lives beside the reading that drives it and the heights it consumes still come out of
     * the production files.
     */
    private fun noticeIsAboveFold(
        blocksAboveDp: List<Int>,
        noticeHeightDp: Int,
        viewportHeightDp: Int,
    ): Boolean = blocksAboveDp.sum() + noticeHeightDp <= viewportHeightDp

    /** The column as it was composed before this fix: header, 418dp frame, gap, gallery, gap, banners. */
    private fun oldOrderStack(): List<Int> = newOrderStack() + listOf(
        frameHeightDp(),
        dpIn(SPACE_OBJECT, "Large"),
        galleryMinDp(),
        dpIn(SPACE_OBJECT, "X2L"),
    )

    /** The column as it is composed now: the same header, and the answer straight after it. */
    private fun newOrderStack(): List<Int> = listOf(
        dpIn(SPACE_OBJECT, "X2L"),
        dpIn(SPACE_OBJECT, "XL"),
    )

    private fun frameHeightDp(): Int = receiptCameraFrameHeightDp().toInt()

    private fun galleryMinDp(): Int = dpAtTopLevel(DIMENS, MIN_TOUCH_TARGET)

    /**
     * The shortest banner this screen can print: `NoticeBanner` pads its row with `Space.Medium` on
     * every side and sets its own line height, so one line is twice the padding plus one line and a
     * wrapped header is that many lines more. `GlassSurface` adds its own border and inner shape, so
     * this is a floor — which is why the fold cases above also state the band instead of a verdict.
     */
    private fun noticeFloorDp(lines: Int): Int {
        val body = noticeBannerBody()
        assertTrue(
            "NoticeBanner no longer pads its row with Space.Medium, so the height this test computes " +
                "for it is not the height it paints:\n$body",
            body.contains(".padding(${SPACE_OBJECT}.${MEDIUM_TOKEN})"),
        )
        val padded = Regex("""lineHeight = fs\((\d+)\)""").find(body)
            ?: throw AssertionError("no lineHeight = fs(n) line inside NoticeBanner — the banner's own text height moved")
        val lineDp = padded.groupValues[1].toInt()
        return 2 * dpIn(SPACE_OBJECT, MEDIUM_TOKEN) + lines * lineDp
    }

    private fun noticeBannerBody(): String {
        val raw = sourceOf(UI_KIT).readText().lineSequence().map { it.trimEnd('\r') }.toList()
        val start = raw.indexOf(NOTICE_BANNER_DECL)
        assertTrue("no $NOTICE_BANNER_DECL in $UI_KIT — the banner whose height is used here is gone", start >= 0)
        val end = (start + 1 until raw.size).firstOrNull { raw[it].startsWith("fun ") || raw[it].startsWith("@Composable") }
            ?: raw.size
        return raw.subList(start, end).joinToString("\n")
    }

    /**
     * B-70 - the wiring, not only the list it feeds. The one caveat-panel call in this composable has to be
     * handed the engine's own lines first and the unsourced-field lines second: drop the second argument and
     * the app is back to printing an invented store name in silence while both `unverifiedFieldCaveatsFa`
     * cases stay green, because those judge the list, not the call. Robolectric resolves no android-all jar
     * on this machine, so this guard reads the source line the way the fold cases above do.
     */
    @Test
    fun theCaveatPanelIsHandedTheEnginesLinesPlusTheUnsourcedFieldLines() {
        val lines = trimmedLines(SCAN_SCREEN)
        val fed = onlyLine(
            lines,
            "(receipt.limitationsFa + unverifiedFieldCaveatsFa(receipt))",
            SCAN_SCREEN,
        )
        val call = onlyLine(
            lines,
            ".takeIf { it.isNotEmpty() }?.let { LimitationsPanel(it) }",
            SCAN_SCREEN,
        )
        assertTrue(
            "the panel call at line ${call + 1} is not fed by the concatenation at line ${fed + 1}",
            call in (fed + 1)..(fed + 3),
        )
        assertTrue(
            "the engine's own limitations must stay first, or a Gemini reading pushes them out: " + lines[fed],
            lines[fed].startsWith("(receipt.limitationsFa + unverifiedFieldCaveatsFa(receipt))"),
        )
    }

    /**
     * B-70's silent arm. The scanner decides which fields may be flagged as unsourced and the card decides what
     * each flagged field is called on the caveat line; nothing ties the two lists together. Add a field on one
     * side, forget it on the other, and the value keeps printing as fact with no compile error and no red case.
     * This reads both lists out of the sources -- each from inside the one function that owns it, so a rename or
     * a reformat elsewhere cannot quietly change what is being judged -- and refuses in four directions: a key
     * the scanner flags with no arm, an arm for a key the scanner no longer flags, the flagged set drifting off
     * the three fields this guard was written for, and an arm whose label constant holds no words.
     */
    @Test
    fun everyFieldTheScannerCanFlagHasItsOwnNonBlankLabelArmOnTheCard() {
        val flagged = flaggableFields()
        assertEquals(
            "the scanner's unverified-field list no longer holds the three fields this guard was written for -- " +
                "a key vanishing from it must be red, not a smaller set judged and passed: $flagged",
            setOf("store_name", "tracking_code", "date_time"),
            flagged,
        )
        val arms = cardArms()
        for (field in flagged - arms.keys) {
            assertTrue(
                "the scanner can flag $field but unverifiedFieldCaveatsFa has no arm for it, so that caveat " +
                    "would be dropped in silence; arms on the card today: ${arms.keys}",
                false,
            )
        }
        for (field in arms.keys - flagged) {
            assertTrue(
                "$field has a label arm on the card but is not in the scanner's flaggable list, so that arm is " +
                    "dead code no reading can ever reach: $arms",
                false,
            )
        }
        val card = sourceOf(SCAN_SCREEN).readText()
        for ((field, labelName) in arms) {
            val declared = Regex("val " + Regex.escape(labelName) + " = ").find(card)
            assertTrue(
                "$field maps to $labelName, which is not declared as a quoted constant in $SCAN_SCREEN -- the " +
                    "caveat would carry a name the card never resolved to words",
                declared != null,
            )
            val words = card
                .substring(declared!!.range.last + 1)
                .lineSequence()
                .first()
                .trim()
                .trim('"')
            assertTrue(
                "$field maps to $labelName whose declaration holds no words between the quotes -- the caveat " +
                    "line would name an empty label: $words",
                words.isNotEmpty(),
            )
        }
    }

    /** The keys `unverifiedTranscriptionFields` can hand back, read from inside that function only. */
    private fun flaggableFields(): Set<String> {
        val code = sourceOf(VISION_SCANNER).readText()
        val open = code.indexOf("fun unverifiedTranscriptionFields")
        assertTrue(
            "no unverifiedTranscriptionFields in $VISION_SCANNER -- this guard would be judging nothing at all",
            open >= 0,
        )
        val body = code.substring(open).substringBefore("\n        }")
        assertTrue(
            "the slice for unverifiedTranscriptionFields stopped before its return -- the eight-space "
                + "brace it cuts on is not this function's end any more, so the guard would judge a "
                + "truncated body and report a missing field instead",
            body.contains("return fields.mapNotNull"),
        )
        return Regex("\"([a-z_]+)\"\\s+to\\s").findAll(body).map { it.groupValues[1] }.toSet()
    }

    /** Key to label constant, read from inside `unverifiedFieldCaveatsFa` on the card only. */
    private fun cardArms(): Map<String, String> {
        val code = sourceOf(SCAN_SCREEN).readText()
        val open = code.indexOf("fun unverifiedFieldCaveatsFa")
        assertTrue(
            "no unverifiedFieldCaveatsFa in $SCAN_SCREEN -- this guard would be judging nothing at all",
            open >= 0,
        )
        val boundary = code.indexOf("\n    }", open)
        assertTrue(
            "the slice for unverifiedFieldCaveatsFa found no closing boundary after it -- without this " +
                "assert a re-indent would silently widen the slice to the rest of the file",
            boundary > open,
        )
        val body = code.substring(open, boundary)
        return Regex("\"([a-z_]+)\"\\s*->\\s*([A-Za-z_][A-Za-z0-9_]*)")
            .findAll(body)
            .associate { it.groupValues[1] to it.groupValues[2] }
    }

    /**
     * The whole `enabled = ...` expression of the save button, joined across however many lines
     * production wraps it over, so a reformat cannot make this guard pass by hiding a lock.
     */
    private fun saveEnabledExpression(): String {
        val lines = trimmedLines(SCAN_SCREEN)
        val open = lines.indexOfFirst { it.startsWith("enabled = ") && it.contains("headline") }
        assertTrue(
            "no save button in $SCAN_SCREEN expresses `enabled = ...` over the headline, so this " +
                "guard would be judging nothing at all",
            open >= 0,
        )
        return lines.drop(open).take(4).joinToString(" ") { it.substringBeforeLast(",") }
    }

    /** The one-line early return inside the save button's `onClick`. */
    private fun saveClickGuard(): String {
        val lines = trimmedLines(SCAN_SCREEN)
        val guard = lines.firstOrNull { it.contains("return@Button") && it.contains("if (") }
        assertTrue(
            "the save button's onClick no longer returns early on a refused figure, so a press on the " +
                "locked button now runs the save path anyway; no `if (...) return@Button` line is left " +
                "in $SCAN_SCREEN",
            guard != null,
        )
        return guard!!
    }

    /** The parameter list of the private headline data class. */
    private fun scanHeadlineDeclaration(): String {
        val code = sourceOf(SCAN_SCREEN).readText()
        val open = code.indexOf("private data class ScanHeadline(")
        assertTrue("no ScanHeadline declaration in $SCAN_SCREEN", open >= 0)
        return code.substring(open).substringBefore("\n)").substringAfter('\n')
    }

    /** The private extension that decides whether a headline came from a refused cloud answer. */
    private fun refusalRule(): String {
        val code = sourceOf(SCAN_SCREEN).readText()
        val open = code.indexOf("private fun VisionScanResult.headlineCameFromARefusal(): Boolean =")
        assertTrue("no refusal rule on VisionScanResult in $SCAN_SCREEN", open >= 0)
        // The rule is the signature line and the one condition under it; the line after them is
        // empty. The earlier slice stopped at a doubled backslash-n, which never occurs in this
        // CRLF file, so it ran into the NEXT function's KDoc and judged the prose around the
        // rule instead of the rule -- a test reading its own explanation.
        return code.substring(open).lineSequence().takeWhile { it.isNotBlank() }.joinToString("\n").trim()
    }

    /** The whole `buildScanHeadline` body: both branches that build a headline. */
    private fun buildScanHeadlineBody(): String {
        val code = sourceOf(SCAN_SCREEN).readText()
        val open = code.indexOf("private fun buildScanHeadline(")
        assertTrue("no buildScanHeadline in $SCAN_SCREEN", open >= 0)
        return code.substring(open).substringBefore("\n/**").trim()
    }

    private fun trimmedLines(relativeUnderMain: String): List<String> =
        sourceOf(relativeUnderMain).readText().lineSequence().map { it.trim() }.toList()

    /** The one line whose whole trimmed content is [needle], failing loudly if it is absent or doubled. */
    private fun onlyLine(lines: List<String>, needle: String, where: String): Int {
        val hits = lines.mapIndexedNotNull { index, line -> if (line == needle) index else null }
        assertEquals(
            "$needle must appear exactly once as a whole line in $where, or the guard would be judging " +
                "the wrong one; found ${hits.size} at ${hits.map { it + 1 }}",
            1,
            hits.size,
        )
        return hits.first()
    }

    /** The dp figure [name] is given inside the `object [objectName]` block of Dimens.kt. */
    private fun dpIn(objectName: String, name: String): Int {
        val code = sourceOf(DIMENS).readText()
        val open = code.indexOf("object $objectName {")
        assertTrue("no object $objectName in $DIMENS", open >= 0)
        return dpFigure(code.substring(open).substringBefore("\n}"), name)
    }

    private fun dpAtTopLevel(relativeUnderMain: String, name: String): Int =
        dpFigure(sourceOf(relativeUnderMain).readText(), name)

    private fun dpFigure(code: String, name: String): Int {
        val figure = Regex("""val\s+${Regex.escape(name)}\s*(?::\s*Dp)?\s*=\s*([\d.]+)\s*\.dp""")
            .find(code)
            ?: throw AssertionError("no dp figure named $name in the Dimens.kt region read")
        return figure.groupValues[1].toFloat().toInt()
    }

    private fun sourceOf(relativeUnderMain: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativeUnderMain")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativeUnderMain")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativeUnderMain under ${System.getProperty("user.dir")} — this guard would " +
                    "otherwise pass by reading nothing",
            )
        }
    }

    private companion object {
        const val SCAN_SCREEN = "ui/screens/ScanScreen.kt"
        const val DIMENS = "ui/theme/Dimens.kt"
        const val UI_KIT = "ui/components/UiKit.kt"
        const val VISION_SCANNER = "domain/vision/ReceiptVisionScanner.kt"

        const val SPACE_OBJECT = "Space"
        const val MEDIUM_TOKEN = "Medium"
        const val MIN_TOUCH_TARGET = "MinTouchTarget"

        /** Dot and call paren, so neither the import line nor a prose mention of the modifier counts. */
        const val SCROLL_OPEN = ".verticalScroll(rememberScrollState())"

        /** The hoisted answer's opening line; the old `if (result == null) {` shape cannot be mistaken for it. */
        const val OUTCOME_OPEN = "visionResult?.let { result ->"

        const val OUTCOME_RESULT_ARG = "result = result,"

        const val CAMERA_OPEN = "ReceiptCameraPreview("

        const val VISION_OUTCOME_DECL = "private fun VisionOutcome("

        const val IDLE_CARD_OPEN = "if (visionResult == null) IdleScanCard()"

        const val BUSY_VISION_OPEN = "if (isVisionScanning) BusyStrip(BusyVisionReadingFa)"

        /** The banner a failed scan prints first — the thing the press is supposed to leave in view. */
        const val FAILURE_BANNER = "NoticeBanner(text = failure.headerFa, tone = failure.tone)"

        /** The two arms of buildScanHeadline's `when`, named so a rearm keeps the branch count honest. */
        const val PICKED_BRANCH_OPEN = "picked != null && pickedConversion != null ->"
        const val PLAIN_BRANCH_OPEN = "reading != null ->"

        const val NOTICE_BANNER_DECL = "fun NoticeBanner("
    }
}
