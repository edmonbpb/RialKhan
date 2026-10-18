package com.rialkhan.app.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The 2026-10-18 voice contract: this app is online-only, so a spoken figure is never voiced by the
 * handset's own engine, and a reading that did not happen has to say so on the screen that asked for it.
 *
 * The defect this exists for shipped once already because nothing pinned it: `ScanScreen` went to
 * `SpeechHelper.speakCloudFirst` while `ManualInputScreen` handed the same figure to
 * `SpeechHelper.speakWithChime`, and `speakWithChime` ends in `TextToSpeech.speak` — the phone's voice,
 * with no key asked and no reason given. 932 JVM tests and seven document checks stayed green through it.
 *
 * WHAT THIS IS AND WHAT IT IS NOT: these are WIRING guards. They read the two screens' sources off disk
 * and hold which function each play control names. They do not fetch audio, do not open a player and do
 * not prove a sound came out of a speaker — that witness is a handset, and the owner's ear is the only
 * instrument here that can take it. The claim kept inside these four cases is exactly as large as that.
 *
 * Stated on purpose rather than left implied: `SettingsScreen` still routes its voice-sheet sample
 * through the handset engine, by owner decision, because that control exists to tell a person what THIS
 * phone's voice sounds like. Its row now names both roads, which is what the last case pins.
 */
class ManualScreenVoiceRouteTest {

    private companion object {
        const val CLOUD_ROUTE = "viewModel.speechHelper.speakCloudFirst"
        const val DEVICE_ROUTE = "speechHelper.speakWithChime"
        const val REFUSAL_RENDER = "voiceReadingMessageFa(readingOutcome)"
    }

    @Test
    fun theManualTabAsksTheCloudAndNeverTheHandsetEngine() {
        val manual = sourceOf("ui/screens/ManualInputScreen.kt")
        assertTrue(
            "the manual tab's play control no longer names the cloud route, so a figure is being " +
                "voiced by something other than Google's online voice with this user's key",
            manual.contains(CLOUD_ROUTE),
        )
        assertFalse(
            "the manual tab went back to the handset's own engine — the exact defect this guard exists " +
                "for, and it survived every other check this repository had",
            manual.contains(DEVICE_ROUTE),
        )
    }

    @Test
    fun theManualTabShowsTheReasonAReadingDidNotHappen() {
        val manual = sourceOf("ui/screens/ManualInputScreen.kt")
        assertTrue(
            "the manual tab reads the outcome flow but renders no sentence, so a refused reading " +
                "would go back to being a silent no-op — which this project counts as a defect",
            manual.contains(REFUSAL_RENDER),
        )
        assertTrue(
            "the reason sentences are owned by CloudVoicePlayer; a second wording invented here would " +
                "let the two tabs disagree about what the same refusal means",
            manual.contains("import com.rialkhan.app.util.voiceReadingMessageFa"),
        )
    }

    @Test
    fun theScanTabStillUsesTheRouteTheOwnerHeardOnHisHandset() {
        val scan = sourceOf("ui/screens/ScanScreen.kt")
        assertTrue(
            "the scan tab stopped using the cloud route that was verified by ear on the owner's phone",
            scan.contains(CLOUD_ROUTE),
        )
        assertFalse(
            "the scan tab was switched to the handset engine, replacing a verified reading silently",
            scan.contains(DEVICE_ROUTE),
        )
    }

    @Test
    fun theVoiceSheetRowNamesBothRoadsWithoutRetypingTheCloudLabel() {
        val settings = sourceOf("ui/screens/SettingsScreen.kt")
        val tail = settings.substringAfter("VoiceSheetRowTailFa =").substringBefore("\n\n")
        assertTrue(
            "the voice sheet stopped saying which of its two controls uses the phone's own engine",
            tail.contains("\\u0645\\u0648\\u062a\\u0648\\u0631"),
        )
        assertTrue(
            "the row re-worded the amount-reading label instead of borrowing the constant that owns it, " +
                "so the two would rot apart",
            tail.contains("CloudReadingLabelFa"),
        )
        assertFalse(
            "Persian was typed into this constant rather than spliced, which is how this repository " +
                "has produced misspelled words before",
            tail.any { it.code in 0x0600..0x06FF || it.code in 0xFB70..0xFDFF },
        )
    }

    /** Fails loudly when the path is wrong, so a guard can never pass by reading nothing. */
    private fun sourceOf(relativePath: String): String {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule.readText()
            fromRoot.isFile -> fromRoot.readText()
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
