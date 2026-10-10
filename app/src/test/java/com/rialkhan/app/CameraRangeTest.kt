package com.rialkhan.app

import com.rialkhan.app.ui.components.CAMERA_CONTROL_GAP_DP
import com.rialkhan.app.ui.components.CAMERA_CONTROL_ROWS
import com.rialkhan.app.ui.components.CAMERA_CONTROL_TARGET_DP
import com.rialkhan.app.ui.components.CAMERA_VIEWFINDER_FLOOR_DP
import com.rialkhan.app.ui.components.CameraControlName
import com.rialkhan.app.ui.components.CameraRequestAnswer
import com.rialkhan.app.ui.components.CameraZoomWindow
import com.rialkhan.app.ui.components.FRAMING_GUIDE_ASPECT
import com.rialkhan.app.ui.components.cameraControlRowHeightDp
import com.rialkhan.app.ui.components.cameraExposureWindow
import com.rialkhan.app.ui.components.cameraNoticeFa
import com.rialkhan.app.ui.components.cameraNoticeFor
import com.rialkhan.app.ui.components.cameraRangeNoticeFor
import com.rialkhan.app.ui.components.cameraRequestAnswerOf
import com.rialkhan.app.ui.components.cameraWindowReadNotice
import com.rialkhan.app.ui.components.cameraZoomWindow
import com.rialkhan.app.ui.components.clampExposureIndex
import com.rialkhan.app.ui.components.clampLinearZoom
import com.rialkhan.app.ui.components.exposureFractionFromIndex
import com.rialkhan.app.ui.components.exposureIndexFromFraction
import com.rialkhan.app.ui.components.exposureSliderEnabled
import com.rialkhan.app.ui.components.figureToShowAfterARefusal
import com.rialkhan.app.ui.components.formatZoomRatio
import com.rialkhan.app.ui.components.framingGuideSize
import com.rialkhan.app.ui.components.pinchZoomIncrement
import com.rialkhan.app.ui.components.pinchedLinearZoom
import com.rialkhan.app.ui.components.receiptCameraFrameHeightDp
import com.rialkhan.app.ui.components.steppedExposureIndex
import com.rialkhan.app.ui.components.steppedLinearZoom
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * B-46 / B-47 / B-48, judged on a bare JVM: no Robolectric, no device, no Gradle.
 *
 * Two kinds of assertion live here and both are able to go red.
 *
 * The first kind calls the pure functions in `CameraRange.kt` with the numbers a real camera
 * publishes, and asserts the value that would be handed to `setZoomRatio` /
 * `setExposureCompensationIndex`. Removing a `coerceIn` from that file is the break: an unclamped
 * value leaves this file's assertions immediately. (`setZoomRatio` is the call and the window carries
 * ratios; the `setLinearZoom` this class used to name was the parameter deleted at `cd623ea`, and a
 * comment that taught it re-created B-56, so B-56 guards the wording as well as the call.)
 *
 * The second kind reads the two production sources off disk and measures their structure, because the
 * complaint in B-46 and B-47 is about *where* a call sits and *what it is passed*, and no unit test
 * on this project can launch a camera. The brace-depth scan below is what makes "the button row is
 * not inside the preview frame" a measurement instead of a comment: put the row back inside the
 * `Box` that holds `AndroidView` and the depth assertion fails.
 *
 * No Persian is typed in this file on purpose - it would be invisible in a diff and a single wrong
 * codepoint would become a permanent, passing assertion. Persian script is matched by its Unicode
 * range (U+0600-U+06FF), which is pure ASCII here and cannot be silently corrupted.
 */
class CameraRangeTest {

    // ---- B-48: zoom never leaves the window the camera published -------------------------

    /** A press past the telephoto end must stop at the end, not ask the camera for 4x on a 2x lens. */
    @Test
    fun zoomAboveThePublishedMaximumIsClampedToIt() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(2f, clampLinearZoom(4f, window), 0f)
    }

    /** The same at the wide end: a gesture cannot ask for 0.2x where the lens starts at 1x. */
    @Test
    fun zoomBelowThePublishedMinimumIsClampedToIt() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(1f, clampLinearZoom(0.2f, window), 0f)
    }

    /** A value already inside the window is left exactly as it is, not nudged to an end. */
    @Test
    fun zoomInsideThePublishedWindowIsUntouched() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 4f)
        assertEquals(1.75f, clampLinearZoom(1.75f, window), 0f)
    }

    /**
     * Some devices publish the two ends the other way round. `coerceIn(4f, 1f)` throws at runtime,
     * so ordering the ends is part of the clamp, not tidying.
     */
    @Test
    fun aReversedZoomWindowIsStillUsable() {
        val reversed = CameraZoomWindow(minLinearZoom = 3f, maxLinearZoom = 1f)
        assertEquals(3f, clampLinearZoom(10f, reversed), 0f)
        assertEquals(1f, clampLinearZoom(0f, reversed), 0f)
    }

    /** A pinch really can hand over NaN when a finger leaves the window; `coerceIn` passes it through. */
    @Test
    fun aNaNZoomRequestBecomesTheBottomOfTheWindow() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        val clamped = clampLinearZoom(Float.NaN, window)
        assertFalse("a NaN ratio is not a value any camera accepts", clamped.isNaN())
        assertEquals(1f, clamped, 0f)
    }

    /** Both button presses move by the step, and each stops at its own end. */
    @Test
    fun buttonZoomMovesAndStopsAtBothEnds() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(1.2f, steppedLinearZoom(1f, steps = 1, window = window), 1e-6f)
        assertEquals(1f, steppedLinearZoom(1f, steps = -1, window = window), 1e-6f)
        assertEquals(2f, steppedLinearZoom(1.9f, steps = 1, window = window), 1e-6f)
        assertEquals(1f, steppedLinearZoom(1.05f, steps = -1, window = window), 1e-6f)
    }

    /** A step of zero would make the button look live while the ratio never moved. */
    @Test
    fun aStepThatCannotWorkFallsBackToTheDefault() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(1.2f, steppedLinearZoom(1f, steps = 1, window = window, step = 0f), 1e-6f)
        assertEquals(1.2f, steppedLinearZoom(1f, steps = 1, window = window, step = -3f), 1e-6f)
    }

    /** Two fingers spreading is multiplicative, and the result is still inside the window. */
    @Test
    fun aPinchIsMultiplicativeAndStillClamped() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(1.5f, pinchedLinearZoom(1f, scaleFactor = 1.5f, window = window), 1e-6f)
        assertEquals(2f, pinchedLinearZoom(1.8f, scaleFactor = 9f, window = window), 1e-6f)
        assertEquals(1f, pinchedLinearZoom(1.2f, scaleFactor = 0.01f, window = window), 1e-6f)
    }

    /** The same gesture whose scale factor is not a number must leave the ratio alone, not set NaN. */
    @Test
    fun aPinchWithAnUnusableScaleLeavesTheRatioWhereItWas() {
        val window = CameraZoomWindow(minLinearZoom = 1f, maxLinearZoom = 2f)
        assertEquals(1.4f, pinchedLinearZoom(1.4f, Float.NaN, window), 0f)
        assertEquals(1.4f, pinchedLinearZoom(1.4f, 0f, window), 0f)
        assertEquals(0f, pinchZoomIncrement(1.4f, Float.NaN), 0f)
    }

    /** The window is read from the ratios the camera publishes, in either order. */
    @Test
    fun theZoomWindowComesFromThePublishedRatios() {
        assertEquals(CameraZoomWindow(1f, 8f), cameraZoomWindow(1f, 8f))
        assertEquals(CameraZoomWindow(1f, 8f), cameraZoomWindow(8f, 1f))
    }

    // ---- B-48: exposure never leaves the window the camera published ----------------------

    /** An index outside the published range would be rejected by the camera, so it is clamped first. */
    @Test
    fun exposureIndexIsClampedToTheCameraRange() {
        val window = cameraExposureWindow(minIndex = -6, maxIndex = 6)
        assertEquals(6, clampExposureIndex(40, window))
        assertEquals(-6, clampExposureIndex(-40, window))
        assertEquals(3, clampExposureIndex(3, window))
    }

    /** The two ends arrive in either order, and a reversed window must not throw. */
    @Test
    fun aReversedExposureWindowIsStillUsable() {
        val window = cameraExposureWindow(minIndex = 6, maxIndex = -6)
        assertEquals(6, clampExposureIndex(99, window))
        assertEquals(-6, clampExposureIndex(-99, window))
        assertTrue("a reversed window is still a window", window.isAdjustable)
    }

    /** The slider only ever asks for an index the camera published, whichever end the drag left. */
    @Test
    fun theExposureSliderOnlyAsksForIndexesTheCameraPublished() {
        val window = cameraExposureWindow(minIndex = -3, maxIndex = 9)
        assertEquals(-3, exposureIndexFromFraction(0f, window))
        assertEquals(9, exposureIndexFromFraction(1f, window))
        assertEquals(-3, exposureIndexFromFraction(-2f, window))
        assertEquals(9, exposureIndexFromFraction(7.5f, window))
        assertEquals(3, exposureIndexFromFraction(0.5f, window))
    }

    /** A fraction that is not a number cannot become an index at all. */
    @Test
    fun anUnusableSliderFractionFallsBackToTheBottom() {
        val window = cameraExposureWindow(minIndex = -2, maxIndex = 6)
        assertEquals(-2, exposureIndexFromFraction(Float.NaN, window))
    }

    /** The handle position and the index it asks for are two views of the same number. */
    @Test
    fun theHandlePositionIsTheIndexItAsksFor() {
        val window = cameraExposureWindow(minIndex = -4, maxIndex = 8)
        for (index in -4..8) {
            assertEquals(
                "index $index",
                index,
                exposureIndexFromFraction(exposureFractionFromIndex(index, window), window),
            )
        }
    }

    /** A camera with no manual exposure publishes an empty window; there is nothing to slide. */
    @Test
    fun aWindowWithNoRangeIsNotSlidable() {
        val flat = cameraExposureWindow(minIndex = 0, maxIndex = 0)
        assertFalse(flat.isAdjustable)
        assertEquals(0, exposureIndexFromFraction(0.9f, flat))
        assertEquals(0f, exposureFractionFromIndex(0, flat), 0f)
        assertEquals(0, steppedExposureIndex(0, steps = 3, window = flat))
    }

    /** The exposure buttons move by whole steps and stop at the published ends. */
    @Test
    fun exposureButtonPressesStopAtTheEnds() {
        val window = cameraExposureWindow(minIndex = -2, maxIndex = 2)
        assertEquals(1, steppedExposureIndex(0, steps = 1, window = window))
        assertEquals(-2, steppedExposureIndex(-1, steps = -1, window = window))
        assertEquals(2, steppedExposureIndex(1, steps = 1, window = window))
    }

    // ---- B-48: the figure the user reads --------------------------------------------------

    /** A zoom ratio is shown as a number; an unusable one is shown as a dash, never as "NaN". */
    @Test
    fun theZoomFigureIsANumberOrADash() {
        assertEquals("1", formatZoomRatio(1f, digits = 0))
        assertEquals("2.5", formatZoomRatio(2.46f))
        assertEquals("-", formatZoomRatio(Float.NaN))
        assertNotEquals("NaN", formatZoomRatio(Float.NaN))
    }

    // ---- B-46: the controls are a row below the frame, not an overlay on the picture ------

    /** The shutter and the torch must not sit inside the `Box` that holds the live preview. */
    @Test
    fun theControlRowIsNotInsideThePreviewFrame() {
        val source = sourceOf("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt")
        val preview = source.indexOf(FRAME_MARKER)
        val controls = source.indexOf(CONTROLS_MARKER)
        if (preview < 0) fail("no $FRAME_MARKER in ReceiptCameraPreview.kt: the preview is not there to measure")
        if (controls < 0) fail("no $CONTROLS_MARKER in ReceiptCameraPreview.kt: there is no control row to place")

        assertTrue("the control row has to come after the frame, not above it", controls > preview)
        val depthAtPreview = braceDepthAt(source, preview)
        val depthAtControls = braceDepthAt(source, controls)
        assertTrue(
            "B-46: the control row is nested inside the preview frame (depth $depthAtControls " +
                "against $depthAtPreview); it has to be a sibling of that Box, one brace out",
            depthAtControls <= depthAtPreview - 1,
        )
        assertFalse(
            "B-46: an overlay alignment is back in the preview",
            source.contains(OVERLAY_ALIGNMENT),
        )
    }

    /** Every control is a real target: at least 48dp of it, and it says what it is. */
    @Test
    fun everyControlHasATouchTargetAndSaysWhatItIs() {
        val source = sourceOf("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt")
        val start = source.indexOf(CONTROLS_MARKER)
        if (start < 0) fail("no $CONTROLS_MARKER in ReceiptCameraPreview.kt")
        val row = source.substring(start)

        assertTrue(
            "the controls are not built out of the project's MinTouchTarget",
            row.contains(TOUCH_TARGET),
        )
        val descriptions = Regex("contentDescription").findAll(row).count()
        assertTrue(
            "only $descriptions controls name themselves; each one needs a contentDescription",
            descriptions >= 3,
        )
        assertTrue(
            "the control row carries no Persian label, so the buttons are unlabelled on screen",
            PERSIAN_SCRIPT.containsMatchIn(row),
        )
    }

    // ---- B-55: the guide fits the picture, and the frame is tall enough for both -----------
    //
    // Which kind each of these is, stated because the row is exactly the kind of thing a
    // source-text guard cannot see:
    //   BEHAVIOUR (calls the pure geometry, no Compose, no device):
    //     theFramingGuideIsNeverBiggerThanThePictureItIsDrawnOn
    //     theGuideKeepsTheReceiptsOwnShapeInsideTheViewfinderTheFrameReserves
    //     theCameraFrameIsTallEnoughForTheControlBlockUnderTheViewfinder
    //   WIRING (reads production source; proves the call is wired, never that a rectangle fits):
    //     theGuideIsSizedFromThePictureAndNotFromAFixedRectangle
    //     theScreenGivesTheCameraTheHeightTheFrameArithmeticAsksFor
    //     theFrameArithmeticUsesTheSameFiguresTheControlRowsActuallyDemand
    // Whether the picture is *usable* on a real 1080x1920 screen \u2014 nothing here overlaps anything
    // there \u2014 is not verifiable without the device press.

    /**
     * B-55 BEHAVIOUR. The complaint is a rectangle bigger than the box drawn on it, so the guard is
     * the arithmetic over every box the layout can hand back - including the 132dp strip the old
     * pinned frame left, and boxes that are not numbers at all.
     */
    @Test
    fun theFramingGuideIsNeverBiggerThanThePictureItIsDrawnOn() {
        val boxes = floatArrayOf(0f, 1f, 48f, 132f, 250f, 320f, 600f, -10f, Float.NaN, Float.POSITIVE_INFINITY)
        val aspects = floatArrayOf(FRAMING_GUIDE_ASPECT, 1f, 0.5f, 3f, Float.NaN, -2f)
        val margins = floatArrayOf(0f, 0.5f, 0.8f, 1f, 1.5f, Float.NaN)
        // The rule `framingGuideSize` states for itself: a box that is not a number yields no guide,
        // so the limit for those inputs is zero rather than the NaN the comparison would return.
        fun limitOf(edge: Float): Float = if (edge.isNaN() || edge.isInfinite()) 0f else maxOf(edge, 0f)
        for (w in boxes) {
            for (h in boxes) {
                for (aspect in aspects) {
                    for (margin in margins) {
                        val guide = framingGuideSize(w, h, aspect, margin)
                        val limit = "guide $guide in a box of $w x $h at aspect $aspect margin $margin"
                        assertFalse("$limit is NaN", guide.width.isNaN() || guide.height.isNaN())
                        assertTrue("$limit is negative", guide.width >= 0f && guide.height >= 0f)
                        assertTrue(
                            "$limit overflows the picture width",
                            guide.width <= limitOf(w) + 0.001f,
                        )
                        assertTrue(
                            "$limit overflows the picture height",
                            guide.height <= limitOf(h) + 0.001f,
                        )
                    }
                }
            }
        }
        // The exact defect the row was filed about: the old fixed guide does not fit the old box.
        val oldBox = framingGuideSize(boxWidth = 320f, boxHeight = 132f)
        assertTrue(
            "the guide is still taller than the 132dp strip the pinned frame left: $oldBox",
            oldBox.height <= 132f,
        )
    }

    /**
     * B-55 BEHAVIOUR. The fix must not be "shrink the guide until it fits": at the height the frame
     * now reserves the guide is asked to be at least as big as the one that overflowed, in the
     * receipt shape the guide has always had.
     */
    @Test
    fun theGuideKeepsTheReceiptsOwnShapeInsideTheViewfinderTheFrameReserves() {
        assertEquals(
            "the guide is the rectangle the framing box has always drawn, 250 by 190, as a ratio",
            250f / 190f,
            FRAMING_GUIDE_ASPECT,
            0.001f,
        )
        // 320dp wide is the scan tab's content width on a 360dp screen (Space.XL padding each side);
        // 250dp is the viewfinder floor the new frame leaves after the control block.
        val guide = framingGuideSize(boxWidth = 320f, boxHeight = 250f)
        assertEquals("the guide stops at its share of the picture width", 256f, guide.width, 0.01f)
        assertTrue("the guide leaves the picture's own height: $guide", guide.height <= 250f)
        assertEquals(
            "the guide is no longer the shape a receipt is lined up in",
            guide.width / FRAMING_GUIDE_ASPECT,
            guide.height,
            0.01f,
        )
        assertTrue(
            "the guide got smaller than the one that overflowed, so the frame did not really grow",
            guide.height >= 190f,
        )
    }

    /**
     * B-55 BEHAVIOUR. 300dp was the whole defect: the control block alone is 160dp, so the picture
     * was 132dp. The frame figure now has to be the floor plus the block plus the gap.
     */
    @Test
    fun theCameraFrameIsTallEnoughForTheControlBlockUnderTheViewfinder() {
        assertEquals(
            "three rows of the minimum target with a gap between each pair",
            160f,
            cameraControlRowHeightDp(),
            0.001f,
        )
        assertEquals(
            "B-55: the frame is not floor + block + gap any more, so the picture is being eaten again",
            418f,
            receiptCameraFrameHeightDp(),
            0.001f,
        )
        assertTrue(
            "the frame is still smaller than the 300 it used to be pinned at",
            receiptCameraFrameHeightDp() > 300f,
        )
        assertEquals(
            "the picture that weight(1f) leaves is below the viewfinder floor",
            CAMERA_VIEWFINDER_FLOOR_DP,
            receiptCameraFrameHeightDp() - cameraControlRowHeightDp() - CAMERA_CONTROL_GAP_DP,
            0.001f,
        )
    }

    /**
     * B-55 WIRING. The composable has to measure the box it is given. No amount of reading this file
     * proves a rectangle fits - that is the guard above - but this is what stops the pure function
     * being dead code and the fixed rectangle coming back.
     */
    @Test
    fun theGuideIsSizedFromThePictureAndNotFromAFixedRectangle() {
        val source = sourceOf(PREVIEW_SOURCE)
        assertTrue(
            "B-55: the framing guide is no longer measured from its box, so it can overflow the picture",
            source.contains("framingGuideSize("),
        )
        assertTrue(
            "the guide is drawn outside the measured box, so nothing constrains it any more",
            source.contains("BoxWithConstraints"),
        )
        assertFalse(
            "B-55: the fixed guide rectangle is back, and it is the rectangle that overflowed",
            source.contains(FIXED_GUIDE_SIZE),
        )
        assertTrue(
            "the guide's size no longer comes from the measurement, so where does it come from?",
            source.contains(".size(width = guide.width.dp, height = guide.height.dp)"),
        )
    }

    /**
     * B-55 WIRING. The pinned height in the screen is what created the defect, so the call site is
     * guarded as well as the arithmetic.
     */
    @Test
    fun theScreenGivesTheCameraTheHeightTheFrameArithmeticAsksFor() {
        val source = sourceOf(SCAN_SOURCE)
        val call = source.indexOf(PREVIEW_CALL)
        if (call < 0) fail("no $PREVIEW_CALL call in ScanScreen.kt")
        // The call spreads over more than 1500 characters of state arguments and comments, so the
        // window is sized for the real call rather than for the tightest one that could be written.
        val window = source.substring(call, minOf(source.length, call + 2200))
        assertTrue(
            "B-55: the camera is pinned to a flat height again, so the control block eats the picture",
            window.contains("receiptCameraFrameHeightDp("),
        )
        assertFalse(
            "the frame is pinned to a number again: the arithmetic is the only place 300 belongs",
            window.contains(PINNED_FRAME_HEIGHT),
        )
    }

    /**
     * B-55 WIRING. The frame arithmetic is only true while it mirrors what the rows really demand.
     * Change the theme figure and this goes red on its own - it is the drift guard, not the geometry
     * guard.
     */
    @Test
    fun theFrameArithmeticUsesTheSameFiguresTheControlRowsActuallyDemand() {
        val dimens = sourceOf("app/src/main/java/com/rialkhan/app/ui/theme/Dimens.kt")
        assertEquals(
            "MinTouchTarget is no longer the figure the frame arithmetic reserves per control row",
            CAMERA_CONTROL_TARGET_DP,
            dpFigure(dimens, "MinTouchTarget"),
            0.001f,
        )
        assertEquals(
            "Space.Small is no longer the gap the frame arithmetic counts between the rows",
            CAMERA_CONTROL_GAP_DP,
            dpFigure(dimens, "Small"),
            0.001f,
        )
        val preview = sourceOf(PREVIEW_SOURCE)
        val definition = preview.indexOf(CAMERA_CONTROL_ROW_DEF)
        if (definition < 0) fail("no $CAMERA_CONTROL_ROW_DEF in ReceiptCameraPreview.kt")
        val rest = preview.substring(definition + CAMERA_CONTROL_ROW_DEF.length)
        val next = Regex("\r?\n@Composable\r?\n").find(rest)?.range?.first ?: -1
        // A terminator that cannot match is worse than no terminator at all: the slice silently
        // grows to the rest of the file and the count below stops counting this block. That is what
        // happened on a CRLF checkout, where "\n@Composable\n" matched nothing and the
        // guard reported four rows for a block that has three.
        // `error` and not `fail`: Assert.fail returns Unit, so as the true branch of an assignment it
        // widened `body` to Any and the regex below stopped type-checking. error returns Nothing.
        val body = if (next < 0) {
            error("no @Composable follows the control block, so its body cannot be sliced - refusing " +
                "to count rows in the whole rest of the file")
        } else {
            rest.substring(0, next)
        }
        assertEquals(
            "the control block stopped being the number of rows the frame arithmetic reserves for",
            CAMERA_CONTROL_ROWS,
            Regex("\\bRow\\(").findAll(body).count(),
        )
    }

    // ---- B-56: the lens's answer is read, and a refusal is said -----------------------------
    //
    // Which kind each guard is, stated because none of these can see a lens refuse anything:
    //   BEHAVIOUR (calls the pure mapping on a bare JVM):
    //     aRefusedLensAnswerBecomesASentenceAboutTheControlThatWasRefused
    //     aRefusedFigureIsReplacedByTheOneTheLensIsActuallyAt
    //   WIRING (reads production source; proves the future is observed, not that a user saw it):
    //     everyZoomAndLightRequestIsHandedToTheLensAnswerObserver
    //     theCommentsTeachTheMechanismTheArtifactActuallyHas
    // What the user sees when a real lens refuses a real out-of-window value is not verifiable here.

    /**
     * B-56 BEHAVIOUR. A refused value reaches the caller as a failed future, never as an exception,
     * so the mapping from that future's terminal state to a sentence is the part a JVM can judge -
     * including that a dropped request is said too, and that a value which was taken stays silent.
     */
    @Test
    fun aRefusedLensAnswerBecomesASentenceAboutTheControlThatWasRefused() {
        val applied = cameraRequestAnswerOf(failed = false, cancelled = false, control = CameraControlName.Zoom)
        assertSame(
            "B-56: a request the lens took is being reported as a refusal, so the screen lies",
            CameraRequestAnswer.Applied,
            applied,
        )
        assertEquals(
            "nothing was refused, so something is being said about it",
            null,
            cameraNoticeFor(applied),
        )
        val zoom = cameraRequestAnswerOf(failed = true, cancelled = false, control = CameraControlName.Zoom)
        assertEquals(
            "B-56: the lens said no to a zoom and the screen has nothing to show for it",
            "$ZOOM_WORD_FA $LENS_REFUSED_FA",
            cameraNoticeFor(zoom),
        )
        val light = cameraRequestAnswerOf(failed = true, cancelled = false, control = CameraControlName.Exposure)
        assertEquals(
            "B-56: a refused light index must name the light, not the zoom",
            "$LIGHT_WORD_FA $LENS_REFUSED_FA",
            cameraNoticeFor(light),
        )
        val dropped = cameraRequestAnswerOf(failed = false, cancelled = true, control = CameraControlName.Zoom)
        assertNotNull(
            "B-56: a request dropped before the lens took it is silent again",
            cameraNoticeFor(dropped),
        )
        assertEquals(
            "the sentence is not the camera lead-in the rest of this screen uses",
            "$CAMERA_LEAD_IN_FA$ZOOM_WORD_FA $LENS_REFUSED_FA",
            cameraNoticeFa(cameraNoticeFor(zoom) ?: ""),
        )
    }

    /**
     * B-56 BEHAVIOUR. The row's other half: the figure on the screen has to be the lens's figure. The
     * promised value survives only when the lens publishes nothing to replace it with.
     */
    @Test
    fun aRefusedFigureIsReplacedByTheOneTheLensIsActuallyAt() {
        assertEquals(
            "B-56: after a refusal the screen still shows the number the lens refused",
            2f,
            figureToShowAfterARefusal(promised = 4f, figureFromTheLens = 2f),
            0f,
        )
        assertEquals(
            "a lens that publishes nothing must not move the figure to zero",
            4f,
            figureToShowAfterARefusal(promised = 4f, figureFromTheLens = null),
            0f,
        )
        assertEquals(
            "the light index is the same rule in ints",
            -3,
            figureToShowAfterARefusal(promised = 6, figureFromTheLens = -3),
        )
        assertEquals(
            "the light index is the same rule in ints",
            6,
            figureToShowAfterARefusal(promised = 6, figureFromTheLens = null as Int?),
        )
    }

    /**
     * B-56 WIRING. Every request the viewfinder makes has to be the one that is observed. This cannot
     * show a user seeing a refusal - it shows the future not being thrown away at the call site, which
     * is what the row names at three lines.
     */
    @Test
    fun everyZoomAndLightRequestIsHandedToTheLensAnswerObserver() {
        val source = sourceOf(PREVIEW_SOURCE)
        val observed = Regex("observeLensAnswer\\(").findAll(source).count()
        assertEquals(
            "B-56: the lens answer is observed at fewer places than the camera is asked - " +
                "$observed mentions including its own definition, 4 expected",
            4,
            observed,
        )
        val requests = listOf(
            "setZoomRatio(next)" to "setZoomRatio(next)?.let { lens ->",
            "setExposureCompensationIndex(next)" to "setExposureCompensationIndex(next)?.let { lens ->",
        )
        for ((call, guardedCall) in requests) {
            val calls = Regex(Regex.escape(call)).findAll(source).count()
            val guarded = Regex(Regex.escape(guardedCall)).findAll(source).count()
            assertTrue(
                "B-56: $call is made $calls times and observed $guarded times, so a refusal from the " +
                    "lens is being dropped again",
                calls >= 1 && guarded == calls,
            )
            assertFalse(
                "$call is back inside a caught block, which camera-core 1.5.0 never lets throw",
                source.contains("runCatching { boundCamera?.cameraControl?.$call"),
            )
        }
        assertTrue(
            "the refusal is never put on the statusMessage surface this file already has",
            source.contains("onNotice = { statusMessage = cameraNoticeFa(it) }"),
        )
    }

    /**
     * B-56 WIRING. A comment that teaches a mechanism the artifact does not have re-creates the defect
     * for the next reader, so the false wording is guarded, not just corrected: the unit rule stays
     * (ratios in, `setZoomRatio` called), the invented failure path does not.
     */
    @Test
    fun theCommentsTeachTheMechanismTheArtifactActuallyHas() {
        val preview = sourceOf(PREVIEW_SOURCE)
        val range = sourceOf(CAMERA_RANGE_SOURCE)
        assertFalse(
            "B-56: a comment promises a refusal caught by runCatching, which is not how 1.5.0 answers",
            preview.contains(FALSE_MECHANISM),
        )
        assertTrue(
            "the comment no longer says where a refused value actually goes: a failed future",
            preview.contains("failed future"),
        )
        assertTrue(
            "the lens is being handed linear zoom again while the window carries ratios",
            !preview.contains("cameraControl?.setLinearZoom") && preview.contains("setZoomRatio(next)"),
        )
        assertFalse(
            "the window helper promises a minLinearZoom parameter again; it was deleted at cd623ea",
            range.contains(STALE_LINEAR_ZOOM_PROMISE),
        )
        assertTrue(
            "the window no longer says which call its numbers are meant for",
            range.contains("to `setZoomRatio`"),
        )
    }

    // ---- B-57: each window read alone, and the camera's own support flag --------------------
    //
    //   BEHAVIOUR (pure decision functions, no camera, no Compose):
    //     eachCameraWindowThatFailsNamesTheControlThatFailed
    //     theLightSliderFollowsTheCamerasOwnSupportFlag
    //   WIRING (reads production source; shows the reads are separate and the flag is asked, never
    //     that a user was told anything):
    //     noOneSilentBlockReadsBothCameraWindowsTogether
    //     theSliderIsGatedOnTheFlagRatherThanTheLengthOfTheRange
    // A lens that really refuses to publish a window, and a phone whose camera has no manual light, are
    // both device facts. Nothing here settles either.

    /**
     * B-57 BEHAVIOUR. One bare block for two reads meant one throw greyed out both controls and said
     * nothing; the decision that replaces it has to name the half that failed, and say it in the
     * screen's own lead-in.
     */
    @Test
    fun eachCameraWindowThatFailsNamesTheControlThatFailed() {
        val wide = cameraExposureWindow(minIndex = -12, maxIndex = 12)
        assertEquals(
            "B-57: a zoom window the camera would not publish has to be named as the zoom",
            "$ZOOM_WORD_FA $RANGE_NOT_READ_FA",
            cameraWindowReadNotice(
                zoomReadFailed = true,
                exposureReadFailed = false,
                exposureSupportedByCamera = true,
                exposureWindow = wide,
            ),
        )
        val light = cameraWindowReadNotice(
            zoomReadFailed = false,
            exposureReadFailed = true,
            exposureSupportedByCamera = true,
            exposureWindow = cameraExposureWindow(0, 0),
        )
        assertEquals(
            "B-57: a light window the camera would not publish has to be named as the light",
            "$LIGHT_WORD_FA $RANGE_NOT_READ_FA",
            light,
        )
        assertEquals(
            "B-57: the failure is not put on the statusMessage surface in the screen's own lead-in",
            "$CAMERA_LEAD_IN_FA$LIGHT_WORD_FA $RANGE_NOT_READ_FA",
            cameraNoticeFa(light ?: ""),
        )
        assertEquals(
            "B-57: when both halves failed, the one the zoom buttons lost is not the one named",
            "$ZOOM_WORD_FA $RANGE_NOT_READ_FA",
            cameraWindowReadNotice(
                zoomReadFailed = true,
                exposureReadFailed = true,
                exposureSupportedByCamera = true,
                exposureWindow = cameraExposureWindow(0, 0),
            ),
        )
        assertEquals(
            "B-57: a camera that answered both windows and supports light is being reported as broken",
            null,
            cameraWindowReadNotice(
                zoomReadFailed = false,
                exposureReadFailed = false,
                exposureSupportedByCamera = true,
                exposureWindow = wide,
            ),
        )
        assertEquals(
            "the named range notice is not the same sentence the read uses",
            "$ZOOM_WORD_FA $RANGE_NOT_READ_FA",
            cameraRangeNoticeFor(CameraControlName.Zoom),
        )
    }

    /**
     * B-57 BEHAVIOUR. The support flag is the camera's own answer and the range is only its travel:
     * gating the slider on the range alone shows either a slider that moves nothing or a dead slider
     * on a lens that can do the job.
     */
    @Test
    fun theLightSliderFollowsTheCamerasOwnSupportFlag() {
        val wide = cameraExposureWindow(minIndex = -12, maxIndex = 12)
        val flat = cameraExposureWindow(minIndex = 0, maxIndex = 0)
        assertTrue(
            "a supported camera with travel has to show a live slider",
            exposureSliderEnabled(supportedByCamera = true, window = wide),
        )
        assertFalse(
            "a supported camera with no travel has nothing to slide",
            exposureSliderEnabled(supportedByCamera = true, window = flat),
        )
        assertFalse(
            "B-57: the slider is gated on the published range again; an unsupported lens can publish a " +
                "wide one and the user drags a control that moves nothing",
            exposureSliderEnabled(supportedByCamera = false, window = wide),
        )
        assertFalse(
            "an unsupported camera with an empty window is still unsupported",
            exposureSliderEnabled(supportedByCamera = false, window = flat),
        )
        assertEquals(
            "B-57: a lens that says it has no manual light is never told to the user",
            "$LIGHT_WORD_FA $HAS_NONE_FA",
            cameraWindowReadNotice(
                zoomReadFailed = false,
                exposureReadFailed = false,
                exposureSupportedByCamera = false,
                exposureWindow = wide,
            ),
        )
        assertEquals(
            "B-57: a supported lens whose range is empty is said as having no manual light too",
            "$LIGHT_WORD_FA $HAS_NONE_FA",
            cameraWindowReadNotice(
                zoomReadFailed = false,
                exposureReadFailed = false,
                exposureSupportedByCamera = true,
                exposureWindow = flat,
            ),
        )
    }

    /**
     * B-57 WIRING. "Is one block swallowing two reads?" is a structural question, so the bodies of the
     * caught blocks are read to their own closing brace instead of the file being grepped.
     */
    @Test
    fun noOneSilentBlockReadsBothCameraWindowsTogether() {
        val source = sourceOf(PREVIEW_SOURCE)
        val bodies = runCatchingBlockBodies(source)
        assertTrue(
            "the preview has no caught block at all, so this guard would pass by measuring nothing",
            bodies.isNotEmpty(),
        )
        val doubleRead = bodies.firstOrNull { it.contains("zoomState") && it.contains("exposureState") }
        assertNull(
            "B-57: one block reads both camera windows again, so a throw in either silences the other",
            doubleRead,
        )
        assertTrue(
            "B-57: the camera's own light-support flag is never asked of the camera",
            source.contains(EXPOSURE_SUPPORT_FLAG),
        )
        assertTrue(
            "the named window failure is never built, so a failed read is silent again",
            source.contains("cameraWindowReadNotice("),
        )
    }

    /** B-57 WIRING. The slider's own `enabled` line is where the gate lives. */
    @Test
    fun theSliderIsGatedOnTheFlagRatherThanTheLengthOfTheRange() {
        val source = sourceOf(PREVIEW_SOURCE)
        assertTrue(
            "the control row is not handed the flag and the range together",
            source.contains("canAdjustExposure = exposureSliderEnabled("),
        )
        assertTrue(
            "the slider's enabled line ignores the flag it was handed",
            source.contains("enabled = enabled && canAdjustExposure"),
        )
        assertFalse(
            "B-57: the light slider is gated on the published range again",
            source.contains("enabled = enabled && exposureWindow.isAdjustable"),
        )
    }

    // ---- B-47: the sensor follows real state, and the torch dies with the composable ------
    /** `active = true` as a constant is the defect itself: it binds for the whole life of the tab. */
    @Test
    fun theScreenDoesNotHardCodeTheCameraAsAlwaysActive() {
        val source = sourceOf("app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt")
        val call = source.indexOf(PREVIEW_CALL)
        if (call < 0) fail("no $PREVIEW_CALL call in ScanScreen.kt")
        val window = source.substring(call, minOf(source.length, call + 600))
        val argument = ACTIVE_ARGUMENT.find(window)
            ?: error("the $PREVIEW_CALL call passes no active argument at all")
        val value = argument.groupValues[1].trim()
        assertNotEquals(
            "B-47: `active = true` again; the sensor stays bound while the result card is on screen",
            "true",
            value,
        )
        assertTrue(
            "B-47: `active = $value` names no state; it has to follow something real",
            value.isNotEmpty() && value != "false",
        )
    }

    /** Leaving the tab must put the torch out; `unbindAll()` alone leaves the light burning. */
    @Test
    fun leavingTheTabTurnsTheTorchOff() {
        val source = sourceOf("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt")
        val dispose = source.indexOf(DISPOSE_MARKER)
        if (dispose < 0) fail("no $DISPOSE_MARKER in ReceiptCameraPreview.kt: nothing releases the camera")
        val block = source.substring(dispose, minOf(source.length, dispose + 400))
        assertTrue(
            "B-47: onDispose unbinds but never puts the torch out",
            block.contains(TORCH_OFF),
        )
    }

    // ---- reading the two production sources off disk --------------------------------------

    private fun sourceOf(relativePath: String): String {
        val direct = listOf(File(""), File("app"), File(".."), File("../app"), File("../../app"))
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
        val found = direct ?: run {
            var dir: File? = File("").absoluteFile
            var hops = 0
            var hit: File? = null
            while (dir != null && hops < 6) {
                val candidate = File(dir, "app/$relativePath")
                if (candidate.isFile) {
                    hit = candidate
                    break
                }
                dir = dir.parentFile
                hops++
            }
            hit
        }
        // `fail` returns Unit, so a preceding null check does not smart-cast for the compiler; the
        // throw is what makes this path carry a name instead of a NullPointerException.
        return found?.readText()
            ?: throw AssertionError(
                "could not find $relativePath from ${File("").absolutePath}; " +
                    "the guard cannot be judged on a file it never read",
            )
    }

    /**
     * B-57 - the body of every `runCatching {` block in [source], read to its own closing brace with
     * string literals and comments stepped over. "Is one caught block swallowing both window reads?"
     * is a structural question that a `contains` check cannot answer: the two reads and the block that
     * holds them are lines apart, and grepping the file cannot tell whether they are inside one brace
     * pair or two.
     */
    private fun runCatchingBlockBodies(source: String): List<String> {
        val bodies = mutableListOf<String>()
        var from = 0
        while (true) {
            val open = source.indexOf(RUNCATCHING_OPEN, from)
            if (open < 0) break
            var cursor = open + RUNCATCHING_OPEN.length
            var depth = 1
            while (cursor < source.length && depth > 0) {
                when {
                    source.startsWith("\"\"\"", cursor) -> {
                        val end = source.indexOf("\"\"\"", cursor + 3)
                        cursor = if (end < 0) source.length else end + 3
                    }
                    source[cursor] == '"' -> {
                        var j = cursor + 1
                        while (j < source.length && source[j] != '"') {
                            j += if (source[j] == '\\') 2 else 1
                        }
                        cursor = j + 1
                    }
                    source.startsWith("//", cursor) -> {
                        val end = source.indexOf('\n', cursor)
                        cursor = if (end < 0) source.length else end
                    }
                    source.startsWith("/*", cursor) -> {
                        val end = source.indexOf("*/", cursor + 2)
                        cursor = if (end < 0) source.length else end + 2
                    }
                    source[cursor] == '{' -> {
                        depth++
                        cursor++
                    }
                    source[cursor] == '}' -> {
                        depth--
                        if (depth == 0) break
                        cursor++
                    }
                    else -> cursor++
                }
            }
            bodies.add(source.substring(open + RUNCATCHING_OPEN.length, cursor))
            from = cursor + 1
        }
        return bodies
    }

    /**
     * The brace depth at [offset], counting only real code: comments and string literals are
     * skipped, so a brace inside a Persian sentence or a KDoc cannot move the answer.
     */
    private fun braceDepthAt(source: String, offset: Int): Int {
        var depth = 0
        var i = 0
        while (i < offset && i < source.length) {
            when {
                source.startsWith("//", i) -> {
                    val end = source.indexOf('\n', i)
                    i = if (end < 0) source.length else end
                }
                source.startsWith("/*", i) -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                }
                source.startsWith("\"\"\"", i) -> {
                    val end = source.indexOf("\"\"\"", i + 3)
                    i = if (end < 0) source.length else end + 3
                }
                source[i] == '"' -> {
                    var j = i + 1
                    while (j < source.length && source[j] != '"') {
                        j += if (source[j] == '\\') 2 else 1
                    }
                    i = j + 1
                }
                source[i] == '{' -> {
                    depth++
                    i++
                }
                source[i] == '}' -> {
                    depth--
                    i++
                }
                else -> i++
            }
        }
        return depth
    }

    private companion object {
        const val FRAME_MARKER = "AndroidView(factory = { previewView }"
        const val CONTROLS_MARKER = "CameraControlRow("
        const val OVERLAY_ALIGNMENT = "Alignment.BottomCenter"
        const val TOUCH_TARGET = "MinTouchTarget"
        const val PREVIEW_CALL = "ReceiptCameraPreview("
        const val DISPOSE_MARKER = "onDispose"
        const val TORCH_OFF = "enableTorch(false)"

        // B-55 - the two shapes that made the guide overflow, pinned as text so putting either back
        // reddens a guard instead of being a code review finding.
        const val PREVIEW_SOURCE = "app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt"
        const val SCAN_SOURCE = "app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt"
        const val FIXED_GUIDE_SIZE = ".size(width = 250.dp, height = 190.dp)"
        const val PINNED_FRAME_HEIGHT = ".height(300.dp)"
        const val CAMERA_CONTROL_ROW_DEF = "private fun CameraControlRow("

        // B-56 - the words a refusal sentence is built from, pinned as codepoints rather than as a
        // shape on screen: this project's Write path has been measured substituting glyphs inside RTL
        // prose and still reporting success, so a guard that compared the words as typed could go red
        // on a correct file or green on a corrupted one.
        const val ZOOM_WORD_FA = "\u0628\u0632\u0631\u06AF\u200C\u0646\u0645\u0627\u06CC\u06CC"
        const val LIGHT_WORD_FA = "\u0646\u0648\u0631 \u062F\u0633\u062A\u06CC"
        const val LENS_REFUSED_FA = "\u067E\u0630\u06CC\u0631\u0641\u062A\u0647 \u0646\u0634\u062F"
        const val CAMERA_LEAD_IN_FA = "\u062E\u0637\u0627\u06CC \u062F\u0648\u0631\u0628\u06CC\u0646: "
        const val CAMERA_RANGE_SOURCE = "app/src/main/java/com/rialkhan/app/ui/components/CameraRange.kt"

        /** The mechanism the corrected comment used to teach, which camera-core 1.5.0 does not have. */
        const val FALSE_MECHANISM = "refused inside runCatching"

        /** The parameter the window helper's KDoc used to promise; it was deleted at `cd623ea`. */
        const val STALE_LINEAR_ZOOM_PROMISE = "is passed in so a caller that knows otherwise"

        // B-57 - "could not be read" and "does not have", as codepoints, and the flag the row says was
        // never asked of the camera.
        const val RANGE_NOT_READ_FA = "\u062E\u0648\u0627\u0646\u062F\u0647 \u0646\u0634\u062F"
        const val HAS_NONE_FA = "\u0646\u062F\u0627\u0631\u062F"
        const val EXPOSURE_SUPPORT_FLAG = "isExposureCompensationSupported"
        const val RUNCATCHING_OPEN = "runCatching {"

        /** The dp figure [name] is given in [source]; a name that is not a dp line is a failed guard. */
        fun dpFigure(source: String, name: String): Float {
            val figure = Regex("""val\s+${Regex.escape(name)}\s*(?::\s*Dp)?\s*=\s*([\d.]+)\s*\.dp""")
                .find(source)
                ?: throw AssertionError("no dp figure named $name in the source read")
            return figure.groupValues[1].toFloat()
        }
        val ACTIVE_ARGUMENT = Regex("""active\s*=\s*([A-Za-z_][A-Za-z0-9_.()]*)""")
        val PERSIAN_SCRIPT = Regex("[\\u0600-\\u06FF]")
    }
}