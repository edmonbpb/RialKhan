package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B-59 - the app must not tell a user a fact about the recogniser it never asked the platform for, and
 * the sentence about where the voice goes has to sit on a surface the person reaches before the
 * microphone opens.
 *
 * B-39 item 1 changed what the app is allowed to know: [currentRecogniserRoute] now asks the device
 * which services answer `RecognitionService.SERVICE_INTERFACE` (the same query
 * `cmd package query-services -a android.speech.RecognitionService` answers in
 * `docs/reports/raw/t13-01-package-visibility.txt`) and whether the framework reports a device-local
 * engine, and [recogniserRouteFor] decides the route from those two answers and nothing else. So the
 * claim this file guards is no longer "nothing was measured" - it is **"no route may be published that
 * the two answers do not support"**, and the guard that pins it drives the judgement on inputs the
 * resolver hands it: the package names the owner's handset reported, and the three shapes the on-device
 * answer takes (yes, no, and API 24-30 where the question does not exist).
 *
 * What is still NOT measured anywhere in this file, and no case here may be read as claiming it: which
 * engine answered the last session, whether a fa-IR *model* is downloadable (`checkRecognitionSupport`
 * reports that on a callback a pre-microphone disclosure cannot wait for), and any logcat. The device
 * half of B-39 belongs to the controller's handset run.
 *
 * Plain JUnit over the pure judgement plus source pins for the wiring a JVM cannot invoke. Persian that
 * has to match exactly is written as `\uXXXX` escapes so this file stays pure ASCII and no guard can
 * pass on a mangled shape of a sentence.
 *
 * Deliberate breaks, one per case group, and they do not redden each other's guard:
 *  1. the named break for the routing rule - delete the `onDeviceEnginePresent == false` guard in
 *     [recogniserRouteFor] so Google's packages alone become `OnlineEngineAnswered`:
 *     [aGooglePackageOnItsOwnNeverNamesTheNetwork] reddens on both fixtures (a device-local engine is
 *     present, and API 24-30 cannot answer), while [nothingResolvedIsStillNotARoute] and
 *     [theNetworkIsNamedOnlyWhenThePlatformSaysNothingAnswersLocally] stay green;
 *  2. drop the `GoogleRecogniserPackages` membership test so any resolved package is treated as
 *     Google's: [aServiceTheAppDidNotMeasureIsNeverCalledGoogles] reddens twice (the route, then the
 *     engine name in its sentence) and [theMeasuredGooglePackagesAreTheOnesTheReportNames] stays green;
 *  3. put the constant back - `currentRecogniserRoute` returning a hardcoded route again:
 *     [theRouteComesFromTwoPlatformAnswersNotFromAConstant] reddens on the delegation pin, which is the
 *     exact B-59 claim the old stub carried; nothing else moves, because no wording changed;
 *  4. answer `RecogniserRouteUnknownFa` for `TransportNotMeasured`, so a device the app *did* ask is
 *     told the app never asks: [theUnmeasuredRouteSaysTheAppCannotTellAndNamesNoEngine] stays green and
 *     [theAskedButUnnamedRouteNeverClaimsTheAppNeverAsked] plus
 *     [everyRouteStateHasItsOwnSentenceAndOnlyMeasuredOnesNameAnEngine] redden;
 *  5. remove the `<queries>` block from `AndroidManifest.xml`, which makes every real device look like
 *     it has no recogniser: [theProbeCanActuallySeeTheRecognitionService] reddens;
 *  6. move the notice below the sheet's buttons, or take it out:
 *     [theVoiceSheetRendersTheRouteNoticeBeforeItsControls] reddens.
 */
class MicRouteDisclosureHonestyTest {

    private val routeSentence = recogniserRouteFa(RecogniserRoute.NotMeasured)

    // ---- the judgement production is wired into -------------------------------------------

    /**
     * B-39: an empty answer is not a route. A device that offers no recognition service, or one where
     * the app has no visibility of it, must still be told the app cannot say - never be assigned an
     * engine by default. This is the old `NotMeasured` claim, now earned rather than hardcoded.
     */
    @Test
    fun nothingResolvedIsStillNotARoute() {
        for (onDeviceEnginePresent in listOf(false, true, null)) {
            assertEquals(
                "no service resolved, so nothing can be claimed about where audio goes " +
                    "(onDeviceEnginePresent=$onDeviceEnginePresent)",
                RecogniserRoute.NotMeasured,
                recogniserRouteFor(emptyList(), onDeviceEnginePresent),
            )
        }
    }

    /**
     * B-39's honesty core: the package names say *whose service is installed*, not whether this
     * session's audio leaves the handset. A Google recogniser plus a device-local engine, or a Google
     * recogniser on an API level that cannot answer the question (24-30, where
     * `isOnDeviceRecognitionAvailable` does not exist), is not evidence about the network.
     */
    @Test
    fun aGooglePackageOnItsOwnNeverNamesTheNetwork() {
        for (onDeviceEnginePresent in listOf(true, null)) {
            assertEquals(
                "the app named the network without the platform ruling out a local engine " +
                    "(onDeviceEnginePresent=$onDeviceEnginePresent)",
                RecogniserRoute.TransportNotMeasured,
                recogniserRouteFor(GOOGLE_RECOGNISER_PACKAGES, onDeviceEnginePresent),
            )
        }
    }

    /**
     * The one combination that does license the online sentence: every candidate is a package this
     * fleet measured as Google's, *and* the framework itself reports no device-local engine, so nothing
     * on the handset could answer the session.
     */
    @Test
    fun theNetworkIsNamedOnlyWhenThePlatformSaysNothingAnswersLocally() {
        assertEquals(
            "both halves of the measurement agree, and the route still refused to name them",
            RecogniserRoute.OnlineEngineAnswered,
            recogniserRouteFor(GOOGLE_RECOGNISER_PACKAGES, onDeviceEnginePresent = false),
        )
        assertEquals(
            "one measured Google package of the two is enough: the rule is about every candidate",
            RecogniserRoute.OnlineEngineAnswered,
            recogniserRouteFor(listOf(AIAI_PACKAGE), onDeviceEnginePresent = false),
        )
    }

    /**
     * The case the old three-state type had no name for: a service the app did not measure is in the
     * running. It may not be called Google's, and the order the platform ranks candidates in is the
     * service's call, so a mix cannot be resolved by picking one.
     */
    @Test
    fun aServiceTheAppDidNotMeasureIsNeverCalledGoogles() {
        val fixtures = listOf(
            listOf(THIRD_PARTY_RECOGNISER_PACKAGE),
            listOf(AIAI_PACKAGE, THIRD_PARTY_RECOGNISER_PACKAGE),
            listOf(THIRD_PARTY_RECOGNISER_PACKAGE, SAMSUNG_SPEECH_PACKAGE),
        )
        for (candidates in fixtures) {
            val route = recogniserRouteFor(candidates, onDeviceEnginePresent = false)
            assertEquals(
                "a package outside the measured set was resolved, and the route said otherwise: " +
                    candidates,
                RecogniserRoute.TransportNotMeasured,
                route,
            )
            assertFalse(
                "an engine was named as fact on the branch that only measured a package it does not " +
                    "know: $candidates",
                recogniserRouteFa(route).contains(GOOGLE_ENGINE_TAG),
            )
        }
    }

    /**
     * The route set is the wording set: a fourth state would need a sentence, and a sentence with no
     * measurement behind it is the defect this row was filed for. The state that used to claim a
     * device-local model is gone from the type rather than left in it with no producer — its only public
     * answer arrives on a callback this disclosure cannot wait for, so keeping the sentence would have
     * kept the app able to claim the microphone works offline.
     */
    @Test
    fun theRouteSetIsExactlyTheThreeStatesThisAppCanJustify() {
        assertEquals(
            "the route set changed: " + RecogniserRoute.entries.joinToString(),
            listOf(
                RecogniserRoute.NotMeasured,
                RecogniserRoute.OnlineEngineAnswered,
                RecogniserRoute.TransportNotMeasured,
            ),
            RecogniserRoute.entries.toList(),
        )
    }

    // ---- the wording that follows from a state --------------------------------------------

    /**
     * B-59: the sentence for a route nobody asked about has to admit it is not known, and must name no
     * engine - replacing "no data is sent to Google" with "Google's online engine has it" is the same
     * defect wearing the opposite sign.
     */
    @Test
    fun theUnmeasuredRouteSaysTheAppCannotTellAndNamesNoEngine() {
        assertTrue(
            "the notice no longer admits the app never asks which recogniser answers: $routeSentence",
            routeSentence.contains(NOT_ASKED_CLAUSE),
        )
        assertTrue(
            "the sentence must say it cannot tell WHICH engine, in the words the offline branch uses: " +
                routeSentence,
            routeSentence.contains(WHICH_ENGINE_CLAUSE),
        )
        assertTrue(
            "the limit has to be stated as a possibility, not a denial: $routeSentence",
            routeSentence.contains(MAY_CLAUSE),
        )
        assertTrue(
            "the one thing the user must learn is that the audio can leave the phone: $routeSentence",
            routeSentence.contains(INTERNET_CLAUSE),
        )
        assertFalse(
            "an engine is named as established fact on the branch that says nothing was measured: " +
                routeSentence,
            routeSentence.contains(GOOGLE_ENGINE_TAG),
        )
        assertFalse(
            "the unmeasured branch claims an offline package exists: $routeSentence",
            routeSentence.contains(OFFLINE_PACKAGE_TAG),
        )
    }

    /**
     * Break 4 in the list above: on the branch where the app *did* ask and the answer did not settle a
     * route, telling the user "this app does not ask" is a new lie of the same family. The sentence has
     * to keep the possibility and the locale, claim no engine, and stop claiming the question was never
     * put.
     */
    @Test
    fun theAskedButUnnamedRouteNeverClaimsTheAppNeverAsked() {
        val transport = recogniserRouteFa(RecogniserRoute.TransportNotMeasured)

        assertFalse(
            "the app asked the platform on this branch, and the sentence still says it never does: " +
                transport,
            transport.contains(NOT_ASKED_CLAUSE),
        )
        assertTrue("the possibility the user needs was dropped: $transport", transport.contains(MAY_CLAUSE))
        assertTrue("the audio's possible exit was dropped: $transport", transport.contains(INTERNET_CLAUSE))
        assertTrue("the locale the recogniser is asked in vanished: $transport", transport.contains(LOCALE_TAG))
        assertFalse("an unknown service was called Google's: $transport", transport.contains(GOOGLE_ENGINE_TAG))
        assertFalse("an unknown service was called an offline package: $transport",
            transport.contains(OFFLINE_PACKAGE_TAG))
    }

    /**
     * Three states, three sentences. The measured one keeps the wording it carried before the route
     * probe was wired in, so the probe changed which state is published, never what the words mean.
     * Repointed when the offline-package state was deleted from the type: the two remaining sentences
     * still have to be different from each other, only the measured one may name an engine, and every
     * state that is left must have something to say.
     */
    @Test
    fun everyRouteStateHasItsOwnSentenceAndOnlyTheMeasuredOneNamesAnEngine() {
        val online = recogniserRouteFa(RecogniserRoute.OnlineEngineAnswered)
        val transport = recogniserRouteFa(RecogniserRoute.TransportNotMeasured)

        assertNotEquals("the unmeasured state collapsed into the online wording", routeSentence, online)
        assertNotEquals("the unmeasured state collapsed into the asked-but-unnamed wording", routeSentence, transport)
        assertNotEquals("asked-but-unnamed became the online claim", transport, online)
        assertTrue("the measured state lost the engine it measured: $online", online.contains(GOOGLE_ENGINE_TAG))
        assertFalse(
            "an engine the app did not measure is named as fact on the asked-but-unnamed branch: $transport",
            transport.contains(GOOGLE_ENGINE_TAG),
        )
        assertTrue(
            "a state that no longer claims an offline package still whispers one: " +
                "${listOf(routeSentence, online, transport)}",
            listOf(routeSentence, online, transport).none { it.contains(OFFLINE_PACKAGE_TAG) },
        )
        assertTrue(
            "the measured state forgot the locale the recogniser was asked in: $online",
            online.contains(LOCALE_TAG),
        )
        RecogniserRoute.entries.forEach { state ->
            assertTrue("a route state has no sentence, so the mic opens unexplained: $state",
                recogniserRouteFa(state).isNotBlank())
        }
    }

    /**
     * The shared sentence and the microphone surface must not be able to tell two stories about one
     * recording. A `Context` cannot be built in a plain JVM, so the pair is compared for every state the
     * judgement can return, which is wider than the one state a device would have shown.
     *
     * Renamed on 2026-10-17: the other half of this pair used to be the sign-in door's own copy, and the
     * door is deleted. [guestScopeNoteFa] still carries the same route sentence, and pinning that it
     * carries it is what keeps the sentence the sheet shows from becoming a floating string nothing
     * else stands behind.
     */
    @Test
    fun theSharedSentenceAndTheMicSheetRenderTheSameRoute() {
        RecogniserRoute.entries.forEach { route ->
            val sentence = recogniserRouteFa(route)
            val note = guestScopeNoteFa(route)

            assertTrue("the sheet's notice would be blank, so the mic opens with no disclosure: $sentence",
                sentence.isNotBlank())
            assertTrue(
                "the promise no longer carries the same route sentence the sheet shows, for $route: $note",
                note.contains(sentence),
            )
        }
    }

    // ---- the wiring a JVM cannot invoke ---------------------------------------------------

    /**
     * WIRING, read off the source, and the replacement for the old "the stub returns NotMeasured" pin:
     * the route must come out of [recogniserRouteFor] over two real platform answers. A hardcoded route
     * here - the shape B-39/B-59 was filed about - takes this case red, and nothing else.
     */
    @Test
    fun theRouteComesFromTwoPlatformAnswersNotFromAConstant() {
        val source = sourceOf(SPEECH).readText()

        listOf(
            "fun currentRecogniserRoute(context: Context): RecogniserRoute = recogniserRouteFor(",
            "fun micRouteNoticeFa(context: Context): String = recogniserRouteFa(currentRecogniserRoute(context))",
            "queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)",
            "SpeechRecognizer.isOnDeviceRecognitionAvailable(context)",
        ).forEach { marker ->
            assertEquals(
                "the route stopped being one judgement over a real platform answer, or the notice " +
                    "stopped reading it: $marker",
                1,
                countOf(source, marker),
            )
        }
        // The delegation itself, not just its first line. Asserted one line at a time, the way every other
        // source-reading test here does it (lineSequence over readText): a multi-line literal depends on the
        // line ending of the checkout, and this working tree holds CRLF where git holds LF, so the block as
        // one string could never match and the case failed for a reason that had nothing to do with the code.
        listOf(
            "    recogniserServicePackages(context),",
            "    onDeviceEnginePresent(context),",
        ).forEach { marker ->
            assertEquals(
                "currentRecogniserRoute no longer hands the judgement both platform answers it is named " +
                    "for: $marker",
                1,
                countOf(source, marker),
            )
        }
        assertFalse(
            "the no-context stub is back: a route with no device in sight can only be a constant",
            source.contains("fun currentRecogniserRoute()"),
        )
        assertEquals(
            "a function that answers a route with a literal is the exact defect B-39/B-59 were filed " +
                "about; only recogniserRouteFor may name one, and only from a measured input",
            0,
            Regex("fun \\w+[^=]*= RecogniserRoute\\.").findAll(source).count(),
        )
        assertTrue(
            "the question that does not exist below API 31 must answer `null`, not `false`, or an old " +
                "handset is told its audio is going online",
            source.contains("Build.VERSION_CODES.S"),
        )
    }

    /**
     * WIRING, read off the source: the voice sheet is the surface the register names, and it is mounted
     * (`SettingsScreen`), unlike the live-voice strip. The notice has to be rendered there, above the
     * controls, because a disclosure the person reaches only after the microphone is already open is
     * the half of B-59 no wording on paper could fix.
     */
    @Test
    fun theVoiceSheetRendersTheRouteNoticeBeforeItsControls() {
        val sheet = bodyOf(SHEET, "fun VoiceCustomizationSheet(")

        assertTrue(
            "the voice sheet stopped showing where the voice goes, so the mic opens unexplained: the " +
                "register's ACCEPT names this sheet, not the sign-in door",
            sheet.contains(NOTICE_CALL),
        )
        val noticeAt = sheet.indexOf(NOTICE_CALL)
        val chimeAt = sheet.indexOf(CHIME_BUTTON_CALL)
        assertTrue(
            "the sheet has no test-chime button any more, so this case has nothing to place the notice " +
                "above: $SHEET",
            chimeAt >= 0,
        )
        assertTrue(
            "the route notice moved below the controls that open audio; a user has to read it first",
            chimeAt < 0 || noticeAt in 0 until chimeAt,
        )
    }

    /**
     * WIRING, read off the source. This case used to slice `private fun GuestScopeNote()` out of
     * `ui/screens/LoginScreen.kt` and check that the door built its promise from the route the app
     * holds. Both the composable and the file are deleted (2026-10-17,
     * `docs/reports/raw/no-login-gate-contract-2026-10-17.md`), so that caller cannot be inspected any
     * more - and the claim underneath the case still can, so the case was repointed at the two places
     * the rule actually lives rather than retired:
     *  - the promise builder still takes a measured [RecogniserRoute] and no boolean, which is the shape
     *    B-39's dead door overload had and the reason the old case existed at all;
     *  - the one surface that still renders a route sentence, the voice sheet, gets it from the device
     *     through the composition's own `Context`, and names no engine of its own.
     *
     * `guestScopeNoteFa` has no production caller left - its only readers are this file and
     * `HonestLoginCopyTest` - so if the signature below drifts back to a flag, the thing that reddens is
     * the promise a person can no longer be shown, which is exactly what this row was filed for.
     */
    @Test
    fun theSharedPromiseTakesARouteAndTheSheetAsksTheDevice() {
        val speech = sourceOf(SPEECH).readText()

        assertEquals(
            "the promise builder stopped taking a route state, so a caller can hand it a hardcoded " +
                "answer again",
            1,
            countOf(speech, "internal fun guestScopeNoteFa(route: RecogniserRoute): String"),
        )
        listOf("guestScopeNoteFa(true)", "guestScopeNoteFa(false)").forEach { hardcoded ->
            assertFalse("the dead boolean overload is back: $hardcoded", speech.contains(hardcoded))
        }

        val sheet = bodyOf(SHEET, "fun VoiceCustomizationSheet(")
        assertTrue("the sheet stopped asking the device which route it is in", sheet.contains(NOTICE_CALL))
        assertTrue(
            "the sheet's context never came from the composition, so the route query could not run",
            sheet.contains("LocalContext.current"),
        )
        assertEquals(
            "a surface that names a route state in its own body is asserting an engine it did not " +
                "measure; the notice function is the only way in",
            0,
            countOf(sheet, "RecogniserRoute."),
        )
    }

    /**
     * WIRING, read off the manifest: from `targetSdk` 30 an app sees only the packages it declares, so
     * without this entry the query above returns nothing on a phone full of engines. T-13 measured
     * exactly that (`docs/reports/raw/t13-01-package-visibility.txt`), and a route probe that cannot see
     * the service would silently make every answer `NotMeasured` forever - a green suite over a blind
     * measurement.
     */
    @Test
    fun theProbeCanActuallySeeTheRecognitionService() {
        val manifest = underSrcMain("AndroidManifest.xml").readText()

        assertEquals(
            "the recognition action must be declared for visibility exactly once, or the query that " +
                "feeds the route cannot see any service",
            1,
            countOf(manifest, "<action android:name=\"android.speech.RecognitionService\" />"),
        )
        assertTrue("the <queries> block that carries it is gone", manifest.contains("<queries>"))
    }

    /**
     * The names the routing rule is measured against come from a device report, not from memory: the
     * two packages `cmd package query-services -a android.speech.RecognitionService` returned on the
     * owner's SM-A155F. A rule whose set drifts away from what was measured is a rule about nothing.
     */
    @Test
    fun theMeasuredGooglePackagesAreTheOnesTheReportNames() {
        assertEquals(
            "the set this app may call Google's changed without a device report behind it",
            setOf(AIAI_PACKAGE, GOOGLETTS_PACKAGE),
            GoogleRecogniserPackages.toSet(),
        )
    }

    // ---- helpers, mirroring the house style of ReceiptAnswerTruncationTest -----------------

    /** Resolves a production source file or throws: a source check must not pass by reading nothing. */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} - this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    /** Same rule for a file that sits outside the package directory, such as the manifest. */
    private fun underSrcMain(relativePath: String): File {
        val fromModule = File("src/main/$relativePath")
        val fromRoot = File("app/src/main/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} - this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    /** A literal count, so a pin cannot be satisfied by a mention in a comment written beside the code. */
    private fun countOf(haystack: String, needle: String): Int = haystack.split(needle).size - 1

    /** One function's body, comments dropped, so a promise cannot be satisfied by prose. */
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match could " +
                "be judged instead of the intended one",
            1,
            countOf(code, signature),
        )
        val open = code.indexOf('{', code.indexOf(signature))
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            when (code[cursor]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return code.substring(open + 1, cursor)
                        .lineSequence()
                        .map { it.trim() }
                        .filterNot {
                            it.startsWith("//") || it.startsWith("/*") || it.startsWith("*")
                        }
                        .joinToString("\n")
                }
            }
            cursor++
        }
        throw IllegalStateException("no closing brace for $signature in $relativePath")
    }

    private companion object {
        const val SHEET = "ui/components/VoiceCustomizationSheet.kt"
        const val SPEECH = "util/SpeechHelper.kt"

        /** The call the sheet has to keep making; it takes the device now, so no empty argument list. */
        const val NOTICE_CALL = "micRouteNoticeFa(context)"

        /**
         * The sheet's one remaining control that opens audio, so the notice still has to sit above
         * something. The sample-read button that used to be this anchor is gone: it could only ever
         * voice through the handset's own engine, which is what the product law forbids.
         */
        const val CHIME_BUTTON_CALL = "onClick = onPlayChime"

        /** "Google" as the route sentence spells it - must not appear on an unmeasured branch. */
        const val GOOGLE_ENGINE_TAG = "Google online speech recognition"

        /** The other branch's tag, so the two cannot silently become one sentence. */
        const val OFFLINE_PACKAGE_TAG = "offline speech package"

        /** The locale the recogniser is asked in, from `SpeechHelper.PersianTag`. */
        const val LOCALE_TAG = "fa-IR"

        // The two recognition services the owner's handset reported, kept as one list so the judgement
        // is driven on the inputs its resolver really produces
        // (`docs/reports/raw/t13-01-package-visibility.txt`, lines 10-13).
        const val AIAI_PACKAGE = "com.google.android.apps.miphone.aiai"
        const val GOOGLETTS_PACKAGE = "com.google.android.apps.speech.tts.googletts"
        val GOOGLE_RECOGNISER_PACKAGES = listOf(AIAI_PACKAGE, GOOGLETTS_PACKAGE)

        /** A system speech package from the same report (line 16) that is NOT a measured recogniser. */
        const val SAMSUNG_SPEECH_PACKAGE = "com.samsung.SMT"

        /**
         * A third-party engine's package name. The rule under test is set membership in
         * [GoogleRecogniserPackages], so the string itself carries no claim about any device: this is
         * the shape the old three-state type had no name for, and production really can produce it on a
         * handset where the user installed another voice service.
         */
        const val THIRD_PARTY_RECOGNISER_PACKAGE = "com.voice.service.recogniser"

        /** "nemiporsad" - does not ask. */
        val NOT_ASKED_CLAUSE = faText(
            0x0646, 0x0645, 0x06CC, 0x200C, 0x067E, 0x0631, 0x0633, 0x062F,
        )

        /** "kadam motor" - which engine. */
        val WHICH_ENGINE_CLAUSE = faText(
            0x06A9, 0x062F, 0x0627, 0x0645, 0x0020, 0x0645, 0x0648, 0x062A, 0x0648, 0x0631,
        )

        /** "momken ast" - it may. */
        val MAY_CLAUSE = faText(
            0x0645, 0x0645, 0x06A9, 0x0646, 0x0020, 0x0627, 0x0633, 0x062A,
        )

        /** "internet" in Persian script - the route the user is being warned about. */
        val INTERNET_CLAUSE = faText(
            0x0627, 0x06CC, 0x0646, 0x062A, 0x0631, 0x0646, 0x062A,
        )
    }
}

/** Builds Persian from codepoints so this file stays pure ASCII and a guard cannot pass on a mangled shape. */
private fun faText(vararg codepoints: Int): String = String(codepoints.map { it.toChar() }.toCharArray())
