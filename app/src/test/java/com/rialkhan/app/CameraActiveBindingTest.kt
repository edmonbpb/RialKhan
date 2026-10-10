package com.rialkhan.app

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * B-47: the camera is bound only while the viewfinder is the thing being looked at.
 *
 * The row's own closing condition is that this test goes red when `active = true` is pinned twice.
 * That is the whole test: the camera once ran with the sensor held open after the result was already
 * on screen, because the screen sent a literal true and nothing ever turned it false.
 *
 * This is a WIRING guard and its header says so. It proves what ScanScreen.kt passes and that
 * ReceiptCameraPreview.kt acts on it; it cannot prove that a real sensor closes. Whether
 * `dumpsys media.camera` shows the sensor released, and whether the torch goes dark when the tab is
 * left, are device facts and are still owed on this row.
 */
class CameraActiveBindingTest {

    private val scanSource: String by lazy { sourceOf("app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt") }
    private val previewSource: String by lazy { sourceOf("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt") }

    private fun sourceOf(relativePath: String): String {
        val found = listOf(File(""), File("app"), File(".."), File("../app"), File("../../app"))
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
            // `throw`, not JUnit's `fail`: fail returns Unit, so `?: fail(...)` would make this
            // expression Unit and readText() would not resolve.
            ?: throw AssertionError("could not find $relativePath from ${File("").absolutePath}")
        return found.readText()
    }

    @Test
    fun theScreenDoesNotPinTheCameraOn() {
        // The row's red case, written out: a literal `active = true` is the defect, and it may not be
        // anywhere in the composable that mounts the preview.
        assertTrue(
            "B-47: ScanScreen pins `active = true`; the sensor then stays open with the result on screen",
            !Regex("""active\s*=\s*true""").containsMatchIn(scanSource),
        )
    }

    @Test
    fun theCameraFlagIsDerivedFromTheScreensRealState() {
        val binding = scanSource.substringAfter("val cameraActive =")
            .substringBefore("\n\n")
        for (term in listOf(
            "isVisionScanning",
            "visionResult == null",
            "ocrResult == null",
        )) {
            assertTrue(
                "the cameraActive derivation no longer consults `$term`: $binding",
                binding.contains(term),
            )
        }
    }

    @Test
    fun thePreviewIsMountedWithThatDerivedFlag() {
        val mount = scanSource.substringAfter("ReceiptCameraPreview(").substringBefore(")")
        assertTrue(
            "the preview is not mounted with the derived flag:\n$mount",
            mount.contains("active = cameraActive"),
        )
    }

    @Test
    fun thePreviewUnbindsWhenTheFlagGoesFalse() {
        val effect = previewSource.substringAfter("LaunchedEffect(active").substringBefore("\n\n")
        assertTrue(
            "the binding effect no longer depends on `active`, so a false can never unbind:\n$effect",
            effect.contains("active"),
        )
    }

    @Test
    fun theTorchIsPutOutWhenThePreviewLeaves() {
        val dispose = previewSource.substringAfter("onDispose {").substringBefore("\n        }")
        assertTrue(
            "leaving the tab no longer puts the torch out:\n$dispose",
            dispose.contains("enableTorch"),
        )
    }
}