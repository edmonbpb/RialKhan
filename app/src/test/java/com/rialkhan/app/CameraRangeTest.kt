package com.rialkhan.app

import com.rialkhan.app.ui.components.CameraZoomWindow
import com.rialkhan.app.ui.components.cameraExposureWindow
import com.rialkhan.app.ui.components.cameraZoomWindow
import com.rialkhan.app.ui.components.clampExposureIndex
import com.rialkhan.app.ui.components.clampLinearZoom
import com.rialkhan.app.ui.components.exposureFractionFromIndex
import com.rialkhan.app.ui.components.exposureIndexFromFraction
import com.rialkhan.app.ui.components.formatZoomRatio
import com.rialkhan.app.ui.components.pinchZoomIncrement
import com.rialkhan.app.ui.components.pinchedLinearZoom
import com.rialkhan.app.ui.components.steppedExposureIndex
import com.rialkhan.app.ui.components.steppedLinearZoom
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * B-46 / B-47 / B-48, judged on a bare JVM: no Robolectric, no device, no Gradle.
 *
 * Two kinds of assertion live here and both are able to go red.
 *
 * The first kind calls the pure functions in `CameraRange.kt` with the numbers a real camera
 * publishes, and asserts the value that would be handed to `setLinearZoom` /
 * `setExposureCompensationIndex`. Removing a `coerceIn` from that file is the break: an unclamped
 * value leaves this file's assertions immediately.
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
        val ACTIVE_ARGUMENT = Regex("""active\s*=\s*([A-Za-z_][A-Za-z0-9_.()]*)""")
        val PERSIAN_SCRIPT = Regex("[\\u0600-\\u06FF]")
    }
}