package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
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
 * WHAT THIS IS AND WHAT IT IS NOT: these are WIRING guards. They read the screens' sources off disk
 * and hold which function each play control names. They do not fetch audio, do not open a player and do
 * not prove a sound came out of a speaker — that witness is a handset, and the owner's ear is the only
 * instrument here that can take it. The claim kept inside these cases is exactly as large as that.
 *
 * Stated on purpose rather than left implied: nothing in this repository records a decision that a
 * screen may voice a figure with the handset's own engine, and the register says the opposite. The
 * voice sheet's sample-read button — the one control that could only ever use that engine — is gone,
 * so the row that names both roads is now the whole truth the settings screen has to offer.
 */
class ManualScreenVoiceRouteTest {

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

    /**
     * The row has no button to describe any more, so the two facts it carries are the whole truth:
     * the test chime is rendered on this device, and a spoken figure is fetched over the internet. The
     * words are pinned as the escapes the file holds, because a test that retypes Persian is exactly
     * how this repository has produced a misspelled row before.
     *
     * Break: replace the tail literal in `SettingsScreen` with the old wording (chime plus sample plus
     * "with the phone's own speech engine") — this case reddens on all three words at once.
     */
    @Test
    fun theVoiceSheetRowSaysTheChimeIsLocalAndTheAmountGoesOverTheInternet() {
        val settings = sourceOf("ui/screens/SettingsScreen.kt")
        val tail = settings.substringAfter("VoiceSheetRowTailFa =").substringBefore("\n\n")
        assertTrue(
            "the row stopped naming the test chime, which is now the only control the voice sheet has",
            tail.contains(FA_CHIME),
        )
        assertTrue(
            "the row stopped saying the chime is played on this device, so the row reads as if the " +
                "amount were read there too",
            tail.contains(FA_ON_THIS_DEVICE),
        )
        assertTrue(
            "the row stopped saying the amount is read over the internet, which is the one thing a " +
                "user of this app has to be told",
            tail.contains(FA_OVER_THE_INTERNET),
        )
        assertFalse(
            "Persian was typed into this constant rather than spliced, which is how this repository " +
                "has produced misspelled words before",
            tail.any { it.code in 0x0600..0x06FF || it.code in 0xFB70..0xFDFF },
        )

        // 2026-10-19, measured on the owner's handset: the sheet's own preview card carried one more
        // sentence, and it became false the moment the amount moved to Google's voice -- it claimed
        // the device's pitch and rate shape the reading. The card now reuses this row's constant, so
        // the two surfaces cannot drift apart, and the false sentence is gone.
        val sheet = sourceOf("ui/components/VoiceCustomizationSheet.kt")
        assertTrue(
            "the preview card stopped reusing the row's tail, so the sheet and the row can say " +
                "different things about where a spoken amount comes from",
            sheet.contains("VoiceSheetRowTailFa"),
        )
        assertFalse(
            "the preview card still claims the handset's pitch and rate shape a spoken amount, which " +
                "stopped being true when the amount moved to Google's online voice",
            sheet.contains(FA_FALSE_PITCH_CLAIM),
        )    }

    /**
     * A SOURCE-SHAPE guard, not a behavioural one, and it is worth saying so plainly: it reads the main
     * sources under `ui/` off disk and holds one shape — a file that shows an amount never calls the
     * handset's own engine (`SpeechHelper.speakWithChime`, or `engine?.speak` directly). It runs on a
     * plain JVM and can say nothing about what a speaker does; the witness that an amount is really
     * voiced by the online voice and never by the phone is a handset, and the owner's ear.
     *
     * It walks the tree rather than naming two files, so a third screen added later is covered without
     * anybody remembering to list it, and it fails loudly twice over: an empty walk, or a walk that did
     * not reach the two amount screens this repository already knows about, both redden instead of
     * passing over nothing.
     *
     * Break: add `viewModel.speechHelper.speakWithChime(amount)` to any amount screen under `ui/`, or
     * make one of them call `engine?.speak(` — this case reddens and names the file.
     */
    @Test
    fun noScreenHandsAnAmountToTheHandsetEngine() {
        val screens = sourcesUnder("ui")
        val offenders = screens.filter { file ->
            val text = file.readText()
            showsAnAmount(text) && DEVICE_CALLS.any { text.contains(it) }
        }

        assertTrue(
            "no main source was found under ui/, so this case would pass by reading nothing",
            screens.isNotEmpty(),
        )
        listOf("ui/screens/ManualInputScreen.kt", "ui/screens/ScanScreen.kt").forEach { expected ->
            assertTrue(
                "the walk never reached $expected, so the surface that shipped this defect is not " +
                    "being looked at at all",
                screens.any { it.path.replace('\\', '/').endsWith(expected) },
            )
        }
        assertEquals(
            "a screen that shows an amount is voicing it with the handset's own engine, which is the " +
                "law this whole file exists for: " + offenders.joinToString { it.name },
            emptyList<File>(),
            offenders,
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

    /** Every main source under one package directory; the root itself must exist or this throws. */
    private fun sourcesUnder(packagePath: String): List<File> {
        val candidates = listOf(
            File("src/main/java/com/rialkhan/app/$packagePath"),
            File("app/src/main/java/com/rialkhan/app/$packagePath"),
        )
        val root = candidates.firstOrNull { it.isDirectory } ?: throw IllegalStateException(
            "no main source directory for $packagePath under ${System.getProperty("user.dir")} — " +
                "this case would otherwise pass by reading nothing",
        )
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    /**
     * Deliberately generous: a file counts as showing an amount when it holds the amount word itself,
     * the constant that owns the amount-reading label, or the online reading call. Any of the three is
     * enough, so a screen that spells the amount differently is still covered rather than quietly
     * passing this case.
     */
    private fun showsAnAmount(text: String): Boolean =
        AMOUNT_MARKERS.any { text.contains(it) }

    private companion object {
        /** The sentence the preview card carried before 2026-10-19, spliced from git HEAD. */
        const val FA_FALSE_PITCH_CLAIM = " \u0628\u0631\u0627\u0628\u0631 \u062e\u0648\u0627\u0646\u062f\u0647 \u0645\u06cc\u200c\u0634\u0648\u062f."

        const val CLOUD_ROUTE = "viewModel.speechHelper.speakCloudFirst"
        const val DEVICE_ROUTE = "speechHelper.speakWithChime"
        const val REFUSAL_RENDER = "voiceReadingMessageFa(readingOutcome)"

        /** The two ways a screen can voice a figure with the phone's own engine. */
        val DEVICE_CALLS = listOf("speakWithChime(", "engine?.speak")

        val AMOUNT_MARKERS = listOf(FA_AMOUNT, "CloudReadingLabelFa", "speakCloudFirst")

        /** "test chime" - the control the voice sheet still has, spliced from the chime button's label. */
        const val FA_CHIME = "\\u0632\\u0646\\u06af\\u0020\\u0622\\u0632\\u0645\\u0627\\u06cc\\u0634"

        /** "on this device" - spliced from `SpeechHelper.voiceAvailabilityMessage`. */
        const val FA_ON_THIS_DEVICE = "\\u0631\\u0648\\u06cc\\u0020\\u0627\\u06cc\\u0646\\u0020\\u062f\\u0633\\u062a\\u06af\\u0627\\u0647"

        /** "over the internet" - spliced from `SpeechHelper`'s unmeasured-route sentence. */
        const val FA_OVER_THE_INTERNET = "\\u0627\\u0632\\u0020\\u0631\\u0627\\u0647\\u0650\\u0020\\u0627\\u06cc\\u0646\\u062a\\u0631\\u0646\\u062a"

        /** "amount" - spliced from `CloudReadingLabelFa`. */
        const val FA_AMOUNT = "\\u0645\\u0628\\u0644\\u063a"
    }
}
