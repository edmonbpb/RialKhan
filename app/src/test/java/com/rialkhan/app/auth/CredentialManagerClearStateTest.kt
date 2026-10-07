package com.rialkhan.app.auth

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The three things the delivered sign-out ends, in the order it ends them.
 *
 * Declared here, above every test, because the delivery under test is a *decision* about a sequence of
 * Android calls: no JVM test can run [GoogleSignInLauncher.signOut] — Robolectric resolves no jars on
 * this machine — but the rule it implements (which steps, in what order, and what a failing step costs)
 * is a rule about three names and one shape, and both halves of it are checkable here.
 */
private enum class SignOutStep {
    FirebaseSession,
    CredentialManagerState,
    LegacyPickerRecord,
}

/** The order, stated once. The model below and the source test both read this list, so they cannot drift apart. */
private val SIGN_OUT_ORDER: List<SignOutStep> = listOf(
    SignOutStep.FirebaseSession,
    SignOutStep.CredentialManagerState,
    SignOutStep.LegacyPickerRecord,
)

/** The text each step is recognised by inside the delivered body. */
private val STEP_MARKERS: Map<SignOutStep, String> = mapOf(
    SignOutStep.FirebaseSession to "FirebaseAuth.getInstance().signOut()",
    SignOutStep.CredentialManagerState to "clearCredentialState(ClearCredentialStateRequest())",
    SignOutStep.LegacyPickerRecord to "GoogleSignIn.getClient(",
)

/** What a sign-out run leaves behind: what it reached, and what it swallowed. */
private data class SignOutTrace(val attempted: List<SignOutStep>, val swallowed: List<SignOutStep>)

/**
 * The delivered shape — one `runCatching` per step — as a rule: a step that throws or times out is
 * swallowed where it happened, so every step below it is still reached.
 */
private fun perStepIsolationTrace(failing: Set<SignOutStep>): SignOutTrace {
    val attempted = mutableListOf<SignOutStep>()
    val swallowed = mutableListOf<SignOutStep>()
    for (step in SIGN_OUT_ORDER) {
        attempted += step
        if (step in failing) swallowed += step
    }
    return SignOutTrace(attempted, swallowed)
}

/**
 * The shape the delivery did *not* use: one wrapper around the whole body, where the first failure ends
 * it. Kept here so a test can say in numbers what per-step isolation buys, instead of asserting a shape
 * and calling it safer.
 */
private fun singleWrapperTrace(failing: Set<SignOutStep>): SignOutTrace {
    val attempted = mutableListOf<SignOutStep>()
    val swallowed = mutableListOf<SignOutStep>()
    for (step in SIGN_OUT_ORDER) {
        attempted += step
        if (step in failing) {
            swallowed += step
            return SignOutTrace(attempted, swallowed)
        }
    }
    return SignOutTrace(attempted, swallowed)
}

/** All eight subsets, so no "which combination did you check" is left open. */
private val FAILURE_SETS: List<Set<SignOutStep>> =
    SIGN_OUT_ORDER.fold(listOf<Set<SignOutStep>>(emptySet())) { acc, step -> acc + acc.map { it + step } }

/**
 * The sign-out decision the delivered change made, pinned two ways.
 *
 * First as behaviour: whichever steps fail, all three records are still ended, in order, and the run
 * completes. Second as text: the delivered body really has that shape and not the single-wrapper one,
 * because each of its three `runCatching` blocks holds exactly one of the three steps — which is the
 * whole difference between "a hung Credential Manager costs nothing" and "a hung Credential Manager
 * costs the picker's memory of the address".
 *
 * Nothing here touches Android. The assertion path is three strings, one list, and one source file.
 */
class CredentialManagerClearStateTest {

    private companion object {
        const val LAUNCHER_PATH = "src/main/java/com/rialkhan/app/auth/GoogleSignInLauncher.kt"

        const val SIGN_OUT_SIGNATURE = "suspend fun signOut()"
        const val REVOKE_SIGNATURE = "suspend fun revokeGrants()"

        /** The bound the delivery added with the Credential Manager step; a logout must not hang open. */
        const val BOUNDED_WAIT = "withTimeoutOrNull(SIGN_OUT_WAIT_MS)"

        /** Words that would let one step abort the body, and so skip the steps written after it. */
        val BODY_ABORTERS = listOf("return", "throw", "getOrThrow", "error(")

        /** Gradle may start a unit test in the module or in the root; a tree with no source file is a failure. */
        val MODULE_CANDIDATES = listOf(File("."), File("app"), File(".."))
    }

    @Test
    fun everyStepIsReachedWhicheverOtherStepsFail() {
        for (failing in FAILURE_SETS) {
            val trace = perStepIsolationTrace(failing)
            assertEquals("a failing step must never cost a later one (failing: $failing)", SIGN_OUT_ORDER, trace.attempted)
            assertEquals("exactly the failing steps are swallowed (failing: $failing)", failing, trace.swallowed.toSet())
        }
    }

    /** The new step went *beside* the legacy clear. Reordering it above the Firebase call, or below nothing, is the regression. */
    @Test
    fun theCredentialManagerStepSitsBetweenTheSessionAndTheLegacyRecord() {
        assertEquals(SignOutStep.FirebaseSession, SIGN_OUT_ORDER.first())
        assertEquals(SignOutStep.CredentialManagerState, SIGN_OUT_ORDER[1])
        assertEquals(SignOutStep.LegacyPickerRecord, SIGN_OUT_ORDER.last())
    }

    /**
     * What the shape is worth: under per-step isolation a broken Credential Manager still clears the
     * legacy record, while under one wrapper a broken *first* step costs both records after it. That
     * second outcome is «the picker no longer remembers the address» reported as a successful logout.
     */
    @Test
    fun isolationIsWhatSeparatesTheTwoShapes() {
        val delivered = perStepIsolationTrace(setOf(SignOutStep.CredentialManagerState))
        assertEquals(
            "a hung Credential Manager must not skip the legacy record clear",
            SIGN_OUT_ORDER,
            delivered.attempted,
        )

        val rejected = singleWrapperTrace(setOf(SignOutStep.FirebaseSession))
        assertEquals(
            "the rejected shape: one failure costs every step after it",
            listOf(SignOutStep.FirebaseSession),
            rejected.attempted,
        )
    }

    // ---- the delivered body, read from disk ---------------------------------

    @Test
    fun theDeliveredBodyStillEndsThreeRecordsInThatOrder() {
        val body = signOutBody()

        val positions = SIGN_OUT_ORDER.map { step ->
            val marker = STEP_MARKERS.getValue(step)
            body.indexOf(marker).takeIf { it >= 0 }
                ?: throw AssertionError("signOut lost ${step.name} — no `$marker` in its body")
        }

        assertEquals("the three steps no longer run in the promised order", positions.sorted(), positions)
        assertEquals("two steps are recognised by the same text", SIGN_OUT_ORDER.size, positions.distinct().size)
    }

    /**
     * The test that ties the model to the code: three blocks, and no block holding two steps. Two steps
     * in one `runCatching` is the single-wrapper shape from [isolationIsWhatSeparatesTheTwoShapes].
     */
    @Test
    fun eachStepHasItsOwnRunCatchingAndNoBlockHoldsTwo() {
        val body = signOutBody()
        val blocks = runCatchingBlocks(body)

        assertEquals("signOut no longer wraps each step on its own", 3, blocks.size)
        for (step in SIGN_OUT_ORDER) {
            val marker = STEP_MARKERS.getValue(step)
            val holders = blocks.count { it.contains(marker) }
            assertEquals("`$marker` sits in $holders of the three blocks; it needs exactly its own", 1, holders)
        }
        assertTrue(
            "two steps share one runCatching, so the first of them can end both",
            blocks.none { block -> SIGN_OUT_ORDER.count { block.contains(STEP_MARKERS.getValue(it)) } > 1 },
        )
    }

    /**
     * Two promises the class comment makes and no device can be asked about here: the Credential Manager
     * step is bounded, and sign-out is not revocation. The fallback on the legacy step is pinned too —
     * logout must not need a readable web client id, or an unconfigured app could never sign out.
     */
    @Test
    fun theClearIsBoundedIsNotARevocationAndTheLegacyStepNeedsNoClientId() {
        val blocks = runCatchingBlocks(signOutBody())
        val clearBlock = blocks.firstOrNull { it.contains(STEP_MARKERS.getValue(SignOutStep.CredentialManagerState)) }
            ?: throw AssertionError("clearCredentialState is no longer inside its own runCatching")
        val legacyBlock = blocks.firstOrNull { it.contains(STEP_MARKERS.getValue(SignOutStep.LegacyPickerRecord)) }
            ?: throw AssertionError("the legacy record clear is no longer inside its own runCatching")

        assertTrue("the Credential Manager clear lost its bound, so a hung provider holds the logout open",
            clearBlock.contains(BOUNDED_WAIT))
        assertFalse("signOut now calls revokeAccess: logging out ends a session, it does not withdraw the grant",
            signOutBody().contains("revokeAccess"))
        assertTrue("the legacy step lost its DEFAULT_SIGN_IN fallback, so an unconfigured app cannot sign out",
            legacyBlock.contains("GoogleSignInOptions.DEFAULT_SIGN_IN"))
    }

    /**
     * The body may not abort, and the revocation must stay where it was: `revokeGrants` is the T-38 door
     * out of Drive's 403, and a sign-out that grew a `return` would close it by skipping the legacy step.
     */
    @Test
    fun theBodyCannotAbortAndRevocationStaysInItsOwnDoor() {
        val body = signOutBody()
        for (aborder in BODY_ABORTERS) {
            assertFalse("signOut now contains `$aborder`, which can skip a step written after it", body.contains(aborder))
        }
        assertTrue("revokeGrants no longer calls the one method that withdraws an OAuth grant",
            bodyOf(launcherSource(), REVOKE_SIGNATURE).contains("revokeAccess()"))
    }

    // ---- helpers ------------------------------------------------------------

    private fun signOutBody(): String = bodyOf(launcherSource(), SIGN_OUT_SIGNATURE)

    /**
     * Code only, line by line — the recipe B-23 forced on this repo, because a single regex that deletes
     * every span between a block-comment opener and the next closer swallows real code from any string
     * holding such an opener onward. So: a block comment opens only when its opener is the first thing on
     * its line, and a line whose trimmed content starts with a line-comment marker, a lone star, or a
     * block-comment closer is dropped. Without this, the class comment's own uses of
     * `clearCredentialState` and `revokeAccess` would satisfy the guards below by being prose.
     */
    private fun stripComments(text: String): String {
        val kept = StringBuilder()
        var insideBlock = false
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (insideBlock) {
                if (trimmed.startsWith("*/")) insideBlock = false
                continue
            }
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("*/")) continue
            if (trimmed.startsWith("/*")) {
                insideBlock = !trimmed.endsWith("*/")
                continue
            }
            kept.append(line.replaceFirst(Regex("//[^\\n\\r]*"), "")).append('\n')
        }
        return kept.toString()
    }

    private fun launcherSource(): String {
        val module = MODULE_CANDIDATES.firstOrNull { File(it, LAUNCHER_PATH).isFile }
            ?: throw AssertionError(
                "no GoogleSignInLauncher.kt under ${System.getProperty("user.dir")} — this guard would " +
                    "otherwise pass by reading nothing",
            )
        return stripComments(File(module, LAUNCHER_PATH).readText())
    }

    /** The text of the first block that starts after [signature]. */
    private fun bodyOf(code: String, signature: String): String {
        val start = code.indexOf(signature).takeIf { it >= 0 }
            ?: throw AssertionError("no `$signature` in GoogleSignInLauncher.kt — the door changed shape")
        val open = code.indexOf('{', start).takeIf { it >= 0 }
            ?: throw AssertionError("no body after `$signature`")
        return blockFrom(code, open)
    }

    /** Brace-matched, not line-hunted: these bodies are Kotlin with no brace inside a string or char literal. */
    private fun blockFrom(text: String, openBrace: Int): String {
        var depth = 0
        var cursor = openBrace
        while (cursor < text.length) {
            when (text[cursor]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(openBrace, cursor + 1)
                }
            }
            cursor++
        }
        throw AssertionError("unclosed `{` at offset $openBrace in a ${text.length}-char body")
    }

    /** Every `runCatching { … }` block of [text], in source order, braces included. */
    private fun runCatchingBlocks(text: String): List<String> {
        val needle = "runCatching {"
        val blocks = mutableListOf<String>()
        var from = 0
        while (true) {
            val hit = text.indexOf(needle, from)
            if (hit < 0) return blocks
            blocks += blockFrom(text, text.indexOf('{', hit))
            from = hit + needle.length
        }
    }
}
