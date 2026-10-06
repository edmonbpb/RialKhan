package com.rialkhan.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-13 — the speech services must stay visible to this app on a `targetSdk 36` phone.
 *
 * `SpeechRecognizer.isRecognitionAvailable` and the TextToSpeech engine both answer "not available"
 * when Android's package-visibility rules hide the provider, and the manifest's `<queries>` block is
 * the only thing that keeps them visible. Nothing in Kotlin fails if that block is deleted: the
 * compile stays green, the unit tests stay green, and the voice assistant simply stops working on
 * newer phones. So the claim lives here, read straight off `app/src/main/AndroidManifest.xml`.
 */
class SpeechVisibilityTest {

    private companion object {
        const val RECOGNITION_SERVICE = "android.speech.RecognitionService"
        const val TTS_SERVICE = "android.intent.action.TTS_SERVICE"

        /** The manifest is a source file, so the test reads it from the module — never from a device. */
        fun manifestText(): String {
            val fromModule = File("src/main/AndroidManifest.xml")
            val fromRoot = File("app/src/main/AndroidManifest.xml")
            val file = when {
                fromModule.isFile -> fromModule
                fromRoot.isFile -> fromRoot
                else -> throw IllegalStateException(
                    "AndroidManifest.xml not readable from ${System.getProperty("user.dir")} — " +
                        "this test would otherwise pass by reading nothing",
                )
            }
            return file.readText()
        }

        fun queriesBlock(text: String): String {
            val open = text.indexOf("<queries>")
            val close = text.indexOf("</queries>", open)
            assertTrue("the manifest has no <queries> block at all", open >= 0 && close > open)
            return text.substring(open, close)
        }
    }

    @Test
    fun theRecognitionServiceIsDeclaredInsideQueries() {
        assertTrue(queriesBlock(manifestText()).contains(RECOGNITION_SERVICE))
    }

    @Test
    fun theTtsServiceIsDeclaredInsideQueries() {
        assertTrue(queriesBlock(manifestText()).contains(TTS_SERVICE))
    }

    @Test
    fun eachIntentSitsInsideItsOwnQueriesElement() {
        // An <action> outside <queries> is invisible to the visibility rules, so the block boundary
        // is the part worth pinning — not just the presence of the string somewhere in the file.
        val text = manifestText()
        val outside = text.replace(queriesBlock(text), "")
        assertTrue(outside.indexOf(RECOGNITION_SERVICE) < 0)
        assertTrue(outside.indexOf(TTS_SERVICE) < 0)
    }

    @Test
    fun theVoiceAndCameraPermissionsAreStillRequested() {
        val text = manifestText()
        assertTrue(text.contains("android.permission.RECORD_AUDIO"))
        assertTrue(text.contains("android.permission.CAMERA"))
    }
}
