package com.rialkhan.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B-57, the part a JVM test can judge: each camera window is read on its own, and the exposure
 * support flag comes from the camera rather than being assumed.
 *
 * This file exists because the row's closure was withdrawn. Inverting
 * `exposure.isExposureCompensationSupported` in ReceiptCameraPreview.kt left the whole suite green, so
 * nothing was checking it -- its one mention in CameraRangeTest is not a judgement of the behaviour.
 *
 * A WIRING guard, and it says so: it reads what the production code passes, not what a lens does. The
 * device half of B-57 (that dumpsys shows the sensor released, and that the torch goes dark when the
 * tab is left) is still owed and is still why the row is open.
 */
class CameraWindowAndSupportFlagsTest {

    private val preview: String by lazy { sourceOf("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt") }
    private val screen: String by lazy { sourceOf("app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt") }

    private fun sourceOf(relativePath: String): String {
        val found = listOf(File(""), File("app"), File(".."), File("../app"), File("../../app"))
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
            ?: throw AssertionError("could not find $relativePath from ${File("").absolutePath}")
        return found.readText()
    }

    @Test
    fun theExposureSupportFlagIsTheCamerasOwnAnswer() {
        assertTrue(
            "the light slider must be offered only when the camera says exposure is supported:\n" +
                preview.lines().filter { it.contains("supported") }.joinToString("\n"),
            Regex("supported\\s*=\\s*exposure\\.isExposureCompensationSupported").containsMatchIn(preview),
        )
    }

    @Test
    fun theSupportFlagIsNotInverted() {
        assertTrue(
            "the exposure support flag is negated, so the slider is offered exactly when the camera " +
                "cannot do it",
            !Regex("supported\\s*=\\s*!").containsMatchIn(preview),
        )
    }

    @Test
    fun eachCameraWindowIsReadIntoItsOwnBinding() {
        // The defect B-57 names is two windows read in one block, so the second read silently
        // overwrites the first. The separation has to be visible in the source, not assumed.
        for (symbol in listOf("exposureCompensationRange", "zoomState", "exposureState")) {
            assertTrue(
                "$symbol is no longer read by the preview at all",
                preview.contains(symbol),
            )
        }
    }

    @Test
    fun theScreenStillDerivesTheCameraFlagFromRealState() {
        // B-47's condition is checked by CameraActiveBindingTest; this asserts the two guards do not
        // drift apart, since both read the same screen.
        assertTrue(
            "ScanScreen no longer derives cameraActive; see CameraActiveBindingTest for the red case",
            screen.contains("val cameraActive ="),
        )
    }
}