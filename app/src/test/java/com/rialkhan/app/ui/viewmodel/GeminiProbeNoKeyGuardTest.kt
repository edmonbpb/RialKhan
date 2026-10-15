package com.rialkhan.app.ui.viewmodel

import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.data.network.GeminiProbeVerdict
import com.rialkhan.app.data.network.keyRemovedVerdictVoidedFa
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-37 — «آزمایش کلید با پروب زنده» with no key must not test anything.
 *
 * Measured on the owner's handset (`docs/reports/raw/qa-99-walkthrough-summary.txt`): on the signed
 * release build, which ships `GEMINI_API_KEY` as the empty string, the live-probe button opened a
 * socket anyway and its verdict came back as a DNS transport error — so the person who pressed a
 * button labelled "test the key" was sent off to diagnose resolvers over the plain fact that this
 * device holds no key. [geminiProbeOrSkipWhenNoKey] is the rule that closes it.
 *
 * These tests call it with a probe that records being reached, which is the only way to prove the
 * register's wording — "with a blank key, no network request" — on a JVM. [MainViewModel] cannot be
 * constructed here: it is an `AndroidViewModel` over a Room database and no Robolectric jar resolves
 * on this host — `ReceiptMediaStoreTest` records that measurement, and `AccessStateManagerTest` records
 * only that no Robolectric test exists in the suite yet. So the call site
 * gets wiring checks of its own ([theNetworkProbeIsReachableOnlyThroughTheGuard] and
 * [theKeyButtonAndTheRouteButtonNameTheirOwnPromises], the instrument `DriveSendBusyStateTest` already
 * uses), and the callable cases before them run the rule rather than read it.
 *
 * [theRouteProbeStillRunsKeyless] is the other half of the row and the reason the rule takes
 * `requireKey` at all: four call sites share this probe, three of them route measurements whose
 * keyless answer SPEC.md §5.3 reads as evidence on purpose, and a guard that swallowed those would
 * have traded one dishonest banner for three dead buttons — B-4 in a new coat.
 *
 * B-41 — the guard closed the row above and opened another one of its own: its refused arm published
 * `GeminiHealthStatus.Idle`, and `Idle` is the case both panels read as a claim about history —
 * nothing has ever been tested — so a keyless press deleted a route measurement that had genuinely been
 * taken. The refusal was honest; the erasure was not. [aRefusedPressIsNotShownAsNeverTested] pins the
 * refusal to a sealed case of its own, and the three cases after it pin the
 * mirror half of the same field — a verdict may not outlive the key it was measured with — which
 * [geminiHealthAfterKeyRemoval] decides and [theDeleteButtonWritesTheHealthFieldThroughTheRemovalRule]
 * wires to the delete button.
 *
 * No Persian is typed into the assertions: the refusal is asserted as a case, and its wording is
 * compared only against the wording production builds for that case, so a reworded promise cannot hide
 * behind a copy a test keeps agreeing with itself.
 */
class GeminiProbeNoKeyGuardTest {

    /** A plausible full-length key; the rule under test only ever asks "is it blank". */
    private val aKey = "AIza" + "a".repeat(35)

    private val aProbedAnswer = GeminiHealthStatus.Connected(
        latencyMs = 412L,
        verdict = GeminiProbeVerdict.RouteOpenKeyRefused,
    )

    /**
     * B-37 itself, in three assertions: the probe is never reached, the published state is the
     * no-probe one, and the press does not land in `Error` — which is the case that renders the DNS
     * sentence, the visible face of the defect.
     */
    @Test
    fun aKeyTestWithNoKeyRunsNoProbeAndClaimsNoNetworkVerdict() = runTest {
        var probeReached = false

        val status = geminiProbeOrSkipWhenNoKey("", requireKey = true) {
            probeReached = true
            GeminiHealthStatus.Connected(latencyMs = 5_920L)
        }

        assertFalse("the keyless press reached the network — this is B-37", probeReached)
        assertEquals("a keyless press must publish the state that means this press ran no probe",
            GeminiHealthStatus.NoKeyToTest(), status)
        assertFalse("a keyless press may not be shown as a network error", status is GeminiHealthStatus.Error)
    }

    /**
     * A field of spaces is no key, and the manager already agrees: `checkGeminiConnectivity` adds the
     * `x-goog-api-key` header only `if (apiKey.isNotBlank())`, so a whitespace key sends a keyless
     * probe — the same measurement this row was filed for, under a field that looks filled. Narrowing
     * the guard to `isEmpty()` would let that press through to the socket again.
     */
    @Test
    fun aKeyTestWithAWhitespaceOnlyFieldRunsNoProbeToo() = runTest {
        var probeReached = false

        val status = geminiProbeOrSkipWhenNoKey("   ", requireKey = true) {
            probeReached = true
            GeminiHealthStatus.Connected(latencyMs = 1L)
        }

        assertFalse("a blank-looking field reached the network, so it probed with no header", probeReached)
        assertEquals(GeminiHealthStatus.NoKeyToTest(), status)
    }

    /**
     * The same press asked through a probe that fails loudly instead of recording: reaching it throws,
     * so the guard alone reddens this case. This is the shape of fake the register names — "a spy that
     * fails the test if reached" — and it does not depend on a flag a mutation could forget to set.
     */
    @Test
    fun aKeylessPressHasNowhereToProbe() = runTest {
        val status = geminiProbeOrSkipWhenNoKey("", requireKey = true) {
            error("the connectivity check was reached with no key stored")
        }

        assertEquals(GeminiHealthStatus.NoKeyToTest(), status)
    }

    /**
     * The half that keeps the guard from becoming "never probe": a key test with a key runs the probe
     * exactly once and the probe's own answer is what gets published, object for object. Asserting
     * identity pins that the key-present path was not rewritten, wrapped, or re-decided on the way out.
     */
    @Test
    fun aKeyTestWithAKeyStillProbesOnceAndKeepsItsOwnAnswer() = runTest {
        var probeCalls = 0

        val status = geminiProbeOrSkipWhenNoKey(aKey, requireKey = true) {
            probeCalls++
            aProbedAnswer
        }

        assertEquals("a press with a key must probe, and probe once", 1, probeCalls)
        assertSame("the probe's answer must reach the banner unchanged", aProbedAnswer, status)
    }

    /**
     * A real key's real failure is still said. The guard exists to stop a keyless press from inventing
     * a transport error, not to hide one: on the measured phone a DNS sweep really does fail, and
     * swallowing that here would leave the card on the no-probe state — a button that silently does
     * nothing.
     */
    @Test
    fun aRealKeysHonestTransportErrorIsNotSwallowedByTheGuard() = runTest {
        val failure = GeminiHealthStatus.Error(
            message = "measured, not invented",
            latencyMs = 5_920L,
            verdict = GeminiProbeVerdict.DnsResolutionFailed,
        )

        val status = geminiProbeOrSkipWhenNoKey(aKey, requireKey = true) { failure }

        assertSame(failure, status)
        assertTrue("a key's real DNS failure must stay an Error banner", status is GeminiHealthStatus.Error)
    }

    /**
     * The rule never asks a second question about the key. Format is `apiKeyStoreDecision`'s business,
     * not this one: a half-typed field the store refused is still a key the person means, and its
     * answer is still worth measuring. Tightening the guard to "probe only what validates" would take
     * the verdict away from a user who is mid-way through typing a real key.
     */
    @Test
    fun aKeyTheStoreWouldRefuseStillProbes() = runTest {
        var probeCalls = 0

        val status = geminiProbeOrSkipWhenNoKey("junk", requireKey = true) {
            probeCalls++
            aProbedAnswer
        }

        assertEquals("the guard asks only whether there is a key, never whether it is well-formed",
            1, probeCalls)
        assertTrue("the probe's own answer is published, format comment and all",
            status is GeminiHealthStatus.Connected)
    }

    /**
     * The regression this row would otherwise have created: the probe is shared by four call sites,
     * and three of them ask the ROUTE question — the network tab's real-probe row and the
     * `selectDnsMode` re-measure take it from the parameter's default, the settings ping row says so
     * by name — whose keyless answer SPEC.md §5.3 documents as evidence (400, 404 and a 403 that names
     * no region all prove the path is open). On a keyless release build that is the one measurement a
     * sanctioned user still needs, so a `requireKey = false` press must reach the socket exactly as it
     * always did. Making the guard unconditional, or flipping the default, reddens this test.
     */
    @Test
    fun theRouteProbeStillRunsKeyless() = runTest {
        var probeCalls = 0

        val status = geminiProbeOrSkipWhenNoKey("", requireKey = false) {
            probeCalls++
            aProbedAnswer
        }

        assertEquals("a route probe may not be skipped for want of a key", 1, probeCalls)
        assertSame(aProbedAnswer, status)
        assertTrue(
            "the untouched callers (NetworkSettingsScreen, selectDnsMode) rely on the default staying " +
                "false, so a route press is not silently turned into a key test",
            codeOnly(mainViewModelSource())
                .contains("fun testActiveGeminiConnection(requireKey: Boolean = false)"),
        )
    }

    /**
     * The default is only safe while the two route callers still take it. Nothing else in this file would
     * notice someone editing `NetworkSettingsScreen.kt:159`'s `testActiveGeminiConnection()` or the re-measure inside
     * `selectDnsMode` to pass `requireKey = true`: the seam stays correct, the settings buttons stay
     * correct, and all nine cases above stay green while the keyless route measurement a sanctioned
     * user depends on (SPEC.md §5.3) quietly disappears. So those two sites are pinned by name —
     * exactly one bare call each, and no `requireKey` argument anywhere in that screen.
     */
    @Test
    fun theTwoRouteCallersNobodyElseChecksStillTakeTheDefault() {
        val network = codeOf("ui/screens/NetworkSettingsScreen.kt")
        val model = codeOf("ui/viewmodel/MainViewModel.kt")

        assertEquals("the network tab's real-probe row must keep probing keyless",
            1, countOf(network, "testActiveGeminiConnection()"))
        assertEquals("no screen but the two settings buttons may name a promise",
            0, countOf(network, "testActiveGeminiConnection(requireKey"))
        assertEquals("selectDnsMode re-measures the route, so it must keep the default too",
            1, countOf(model, "testActiveGeminiConnection()"))
    }

    /**
     * The guard is only worth anything if the button goes through it, so the call site is checked by
     * name: the connectivity probe has to sit inside the guard's lambda argument, the caller's promise
     * has to be handed to it, and no health write may take its value straight from the manager.
     * Restoring the old line `_geminiHealth.value = networkManager.checkGeminiConnectivity(...)`
     * reddens this test, and leaving the rule in place while doing that is exactly how a guard dies —
     * the cases above would stay green, because the seam itself would still be correct.
     */
    @Test
    fun theNetworkProbeIsReachableOnlyThroughTheGuard() {
        val body = bodyOf("fun testActiveGeminiConnection(")

        val guard = body.indexOf("geminiProbeOrSkipWhenNoKey(")
        val probe = body.indexOf("checkGeminiConnectivity(")
        assertTrue("the button no longer goes through the guard, so a keyless press reaches the socket",
            guard >= 0)
        assertTrue("the probe call is not readable in the body, so this test would judge nothing",
            probe >= 0)
        assertTrue("the probe is asked before the guard decides, so the guard cannot skip it",
            guard < probe)
        assertTrue("the probe is not an argument of the guard, so it runs whatever the key is",
            body.substring(guard, probe).contains("{"))
        assertTrue("the caller's promise never reaches the guard, so both buttons do the same thing",
            body.contains("geminiProbeOrSkipWhenNoKey(_geminiApiKey.value, requireKey)"))
        assertTrue("the guard's answer is not what the banner reads",
            body.contains("_geminiHealth.value = geminiProbeOrSkipWhenNoKey("))
        assertFalse("a health write bypasses the guard",
            body.contains("_geminiHealth.value = networkManager."))
    }

    /**
     * Which promise each settings button keeps is now written at the call site, and the two rows are
     * one file away from each other — the shape that lets a future edit copy one and change the other.
     * So the screen is checked by count: exactly one key test, exactly one route probe, and no bare
     * call left that would inherit the default and mean whichever way the default is set.
     */
    @Test
    fun theKeyButtonAndTheRouteButtonNameTheirOwnPromises() {
        val screen = sourceOf("ui/screens/SettingsScreen.kt").readText()

        assertEquals("exactly one button may promise a key test",
            1, countOf(screen, "testActiveGeminiConnection(requireKey = true)"))
        assertEquals("exactly one button may promise a route probe",
            1, countOf(screen, "testActiveGeminiConnection(requireKey = false)"))
        assertEquals("no settings button may call the probe without saying which promise it keeps",
            0, countOf(screen, "testActiveGeminiConnection()"))
    }

    /**
     * B-41, the refusal half — a press that was turned down answers with a case of its own, never with
     * `Idle`. The scenario is the one read off the code: the network tab's real probe has published a
     * measured `Connected`, then the AI tab's key button is pressed with nothing stored. B-37's refusal
     * is still what this test proves first, and it does so structurally: the probe is handed an answer
     * and the assertion is that this answer is not what got published, so a guard that had opened the
     * socket would fail here before the wording is ever reached.
     */
    @Test
    fun aRefusedPressIsNotShownAsNeverTested() = runTest {
        val alreadyMeasured = GeminiHealthStatus.Connected(
            latencyMs = 412L,
            verdict = GeminiProbeVerdict.RouteOpenUnknownPath,
        )

        val status = geminiProbeOrSkipWhenNoKey("", requireKey = true) { alreadyMeasured }

        assertTrue("a refused press published the never-tested case again, which both panels read as " +
            "a claim about history", status is GeminiHealthStatus.NoKeyToTest)
        assertNotEquals("the refusal must not be the state the panels spell as nothing ever having run",
            GeminiHealthStatus.Idle, status)
        assertNotEquals("the refusal overwrote the banner with the measurement it refused to take",
            alreadyMeasured, status)
        val refusal = status as GeminiHealthStatus.NoKeyToTest
        assertTrue("the refused state carries no wording of its own, so a panel has to invent some",
            refusal.message.isNotBlank())
    }

    /**
     * B-41, mirror half — a green verdict may not outlive the key it was measured with. Deleting the
     * key moves the banner to the refusal case with the deletion's own sentence; returning `current`
     * from [geminiHealthAfterKeyRemoval] reddens this case.
     */
    @Test
    fun deletingAKeyStripsTheVerdictThatWasMeasuredWithIt() {
        val after = geminiHealthAfterKeyRemoval(aProbedAnswer, removedKey = aKey)

        assertTrue("the panel still advertises the green answer of a key that no longer exists",
            after is GeminiHealthStatus.NoKeyToTest)
        assertEquals("the delete borrows the refused-press sentence instead of naming what happened",
            GeminiHealthStatus.NoKeyToTest(keyRemovedVerdictVoidedFa()), after)
    }

    /**
     * The verdict the deleted key never owned survives the deletion. [aProbedAnswer] is the same shape
     * the keyless route sweep publishes, and `removedKey.isNotBlank()` is the only thing telling it from
     * an answer a stored key produced — drop that test and pressing delete on a device that never held
     * a key silently takes away the route evidence SPEC.md §5.3 says its reader still needs.
     */
    @Test
    fun deletingAKeyThatWasNeverThereLeavesTheRouteVerdictStanding() {
        val after = geminiHealthAfterKeyRemoval(aProbedAnswer, removedKey = "")

        assertSame("a keyless route measurement belongs to no key, so deleting one cannot retire it",
            aProbedAnswer, after)
    }

    /**
     * Only the green claim is key-backed. `SanctionBlocked` and `Error` describe the route, not the
     * credential, and the sanctioned user with no stored key is exactly the reader B-37 refused to
     * silence — voiding their banner on a delete would trade this row back for that one. `Idle` has no
     * measurement to retire, and a refusal already is the answer.
     */
    @Test
    fun deletingAKeyRetiresOnlyTheClaimThatNamedTheKey() {
        val states = listOf(
            GeminiHealthStatus.Idle,
            GeminiHealthStatus.Checking,
            GeminiHealthStatus.SanctionBlocked(latencyMs = 300L),
            GeminiHealthStatus.Error(message = "measured, not invented"),
            GeminiHealthStatus.NoKeyToTest(),
        )

        for (state in states) {
            assertSame("only a green verdict names the key; the rest are route evidence",
                state, geminiHealthAfterKeyRemoval(state, removedKey = aKey))
        }
    }

    /**
     * The rule is worth nothing if the delete button does not route the field through it, so the call
     * site is pinned the way the probe's already is: the banner has to be written from the rule, handed
     * the key the store held a moment before. Deleting that write reddens the first two assertions;
     * blanking the field before reading it back reddens the last two, and leaves the rule unable to
     * tell a held key from a device that never had one.
     */
    @Test
    fun theDeleteButtonWritesTheHealthFieldThroughTheRemovalRule() {
        val body = bodyOf("fun clearGeminiApiKey(")

        assertTrue("the banner keeps advertising a verdict whose key has been deleted",
            body.contains("_geminiHealth.value = geminiHealthAfterKeyRemoval("))
        assertTrue("the rule is not told which key was removed",
            body.contains("geminiHealthAfterKeyRemoval(_geminiHealth.value, removedKey)"))
        val read = body.indexOf("val removedKey = _geminiApiKey.value")
        val blanked = body.indexOf("_geminiApiKey.value = ")
        assertTrue("the key the rule is handed is never read from the field at all", read >= 0)
        assertTrue("the field is blanked before the key is read, so the rule always sees a blank key",
            read < blanked)
    }

    /**
     * Exhaustiveness is the compiler's guard, not this test's — a sealed case missing from a `when`
     * stops the build. What no compiler catches is the cheap way to satisfy it: mapping the new case to
     * a sentence the panel already had, which is exactly how B-41 came to be written. So each panel is
     * required to render the state's own message and nothing else.
     */
    @Test
    fun eachPanelRendersTheRefusalsOwnMessageAndNotASentenceItAlreadyHad() {
        val needle = "is GeminiHealthStatus.NoKeyToTest -> health.message"

        assertEquals("the AI tab does not render the refusal's own wording",
            1, countOf(codeOf("ui/screens/SettingsScreen.kt"), needle))
        assertEquals("the network tab does not render the refusal's own wording",
            1, countOf(codeOf("ui/screens/NetworkSettingsScreen.kt"), needle))
    }

    private fun countOf(haystack: String, needle: String): Int = haystack.split(needle).size - 1

    /**
     * A source file with its comment lines dropped. Every text assertion in this class goes through
     * it, so a promise cannot be satisfied by the prose that describes the promise.
     */
    private fun codeOnly(file: File): String = file.readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

    /**
     * The body of one function of the production ViewModel, comment lines dropped and braces matched.
     * The sources are a tree inside the module, so this reads them from disk; nothing here runs
     * Android, Robolectric or a device.
     */
    private fun bodyOf(signature: String): String {
        val code = mainViewModelSource().readText()
        assertEquals("the signature this test slices on must name exactly one function, or the " +
            "first match could be judged instead of the intended one",
            1, code.split(signature).size - 1)
        val start = code.indexOf(signature)
        assertTrue("no $signature in the file this test reads", start >= 0)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    private fun mainViewModelSource(): File = sourceOf("ui/viewmodel/MainViewModel.kt")

    /**
     * One production source file, tried from the module directory Gradle runs a test task in and from
     * the repository root. A path that resolves to nothing must throw rather than return an empty
     * string, or a source check passes by reading nothing.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
