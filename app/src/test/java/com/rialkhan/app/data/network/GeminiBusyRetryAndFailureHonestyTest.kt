package com.rialkhan.app.data.network

import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-49, B-42 and W1 -- what a network layer says when Google is busy, when Google's edge refuses this
 * address, and when the answer comes back with no text at all.
 *
 * Three measured facts sit behind this class. (1) `docs/reports/raw/ph-00-receipt-gallery-and-the-token-
 * ceiling.txt`: 4 of 8 receipt calls came back `HTTP 503` and the app posted nothing afterwards, because
 * [isModelUnavailableResponse] knew only a 404 and the model-naming 400/403 -- and the same turn pasted
 * Google's own English into a Persian banner (`apiMessage = parsed?.error?.message ?: body.take(240)`).
 * (2) `docs/reports/raw/login-01-firebase-403-and-tunnel.txt`: Google's door answered 403 for the owner's
 * IP while the owner's own tunnel was down, and the sentence this app had for that case ended at "the
 * reason cannot be determined" -- a banner with nothing to do. (3) when thinking alone exhausts
 * `maxOutputTokens`, Google returns `LENGTH`/`MAX_TOKENS` and no text at all, so the user fell through to
 * "the model answered with no text", which names no ceiling (B-44 named the ceiling for a half answer;
 * W1 is the case with no half).
 *
 * Everything here runs on a bare JVM: no socket, no Robolectric, no Gradle, and no sleeping for real.
 * [postWhileGoogleIsBusy] takes the post and the wait as arguments, so the retries are counted and the
 * waits are read off a list instead of measured against a clock.
 *
 * Deliberate breaks, one per item, and which case reddens:
 *  1. `while (true)` in [postWhileGoogleIsBusy] becomes `while (false)` --
 *     [aBusyFiftyThreeIsPostedAgainAndTheWaitsComeFromTheFakeNotTheClock] and
 *     [aServerThatStaysBusyEndsTheRoundInsteadOfHangingTheTurn] redden on the post count. Every policy
 *     and wording case above and below them stays green, because none of them runs the loop: this is the
 *     shape B-49 was filed for, a rule nobody ever executed;
 *  2. drop the register's clause from [geminiRefusalOutsideApiLayerFa] --
 *     [theNoTunnelRefusalNamesTheOneThingTheUserCanStillDo] reddens on the actionable half. The three
 *     claims the honesty guards forbid stay forbidden, so their cases cannot hide behind the new wording;
 *  3. force `text` to null unconditionally in `GeminiClient.interpret` --
 *     [theCeilingSentenceIsAskedOnlyAfterTheAnswerIsFoundToHaveNoText] reddens on the extraction pin,
 *     while [anAnswerWithNoTextAtAllStillNamesTheTokenCeiling] and
 *     [aHalfAnswerIsStillAnAnswerTheScannerGets] stay green by design and
 *     `ReceiptAnswerTruncationTest` stays green because it calls the scanner's own parser, not this file;
 *  4. invert the two orderings -- moving the sanction gate after the refusal, or asking busyness before
 *     [isModelUnavailableResponse] -- reddens [aSanctionIsStillSaidBeforeAnythingIsCalledBusy] and
 *     [anIdGoogleSaysItDoesNotHaveIsSwappedAndNeverWaitedOn] respectively, and nothing else.
 *
 * No Persian is typed into this file. The wording is compared against the functions and constants that
 * production builds it with -- [busyServersFa], [geminiRefusalOutsideApiLayerFa],
 * [ReceiptVisionScanner.truncatedAnswerProblemFa] -- and the five needles that must be quoted or forbidden
 * are codepoints, so a reworded promise cannot hide behind a copy a test keeps agreeing with itself, and
 * a hand-typed phrase cannot certify its own misspelling.
 */
class GeminiBusyRetryAndFailureHonestyTest {

    // ---- fixtures, Latin on purpose -------------------------------------------------------------

    /** The 503 body Google writes when the model is short-handed, as the phone saw it four times in eight. */
    private val busyBody =
        """{"error":{"code":503,"message":"This model is currently experiencing high demand. Try again later.","status":"UNAVAILABLE"}}"""

    private val notFoundBody =
        """{"error":{"code":404,"message":"Models/gemini-2.5-flash was not found.","status":"NOT_FOUND"}}"""

    /** The documented 403 that names the id: a model problem, and the one case a swap is allowed for. */
    private val modelRefusalBody =
        """{"error":{"code":403,"message":"Publisher Model gemini-2.5-flash is not available for this project.","status":"PERMISSION_DENIED"}}"""

    private val sanctionBody =
        """{"error":{"code":403,"message":"User location is not supported for the API use.","status":"PERMISSION_DENIED"}}"""

    /** A gateway page: not the API's own JSON, and the exact shape that used to be pasted into Persian prose. */
    private val gatewayPage = "<!DOCTYPE html><html><body>502 Bad Gateway from the edge</body></html>"

    /** The attempts line stands in for the Persian original; nothing here judges its wording. */
    private val attemptsLine = "models tried: gemini-2.5-flash"

    private val cutJson = """{"raw_text":"Shop 7 total 1500000"""

    // ---- the needles, as codepoints -------------------------------------------------------------

    /** The register's own promise to a user waiting on a busy server (row B-49). */
    private val busyPromiseFa = "\u0633\u0631\u0648\u0631\u0647\u0627 \u0634\u0644\u0648\u063a\u200c\u0627\u0646\u062f\u060c \u062f\u0627\u0631\u0645 \u062a\u0644\u0627\u0634 \u0645\u06cc\u200c\u06a9\u0646\u0645"

    /** What the measured 403 proves, and the one action it supports (row B-42). */
    private val ipRefusalSeenFa = "\u0633\u0631\u0648\u0631\u0650 \u06af\u0648\u06af\u0644 \u0627\u06cc\u0646 \u0646\u0634\u0627\u0646\u06cc\u0650 IP \u0631\u0627 \u0646\u0645\u06cc\u200c\u067e\u0630\u06cc\u0631\u062f"

    private val tunnelActionFa = "\u0627\u06af\u0631\u0020\u0641\u06cc\u0644\u062a\u0631\u0634\u06a9\u0646\u0020\u0631\u0648\u0634\u0646\u0020\u0627\u0633\u062a\u0020\u062e\u0631\u0648\u062c\u06cc\u0650\u0020\u0622\u0646\u0020\u0631\u0627\u0020\u0639\u0648\u0636\u0020\u06a9\u0646"

    private val notFromApiLayerFa = "\u0646\u0631\u0633\u06cc\u062f\u0647 \u0627\u0633\u062a"

    private val causeUndeterminedFa = "\u0646\u0645\u06cc\u200c\u062a\u0648\u0627\u0646 \u062a\u0639\u06cc\u06cc\u0646 \u06a9\u0631\u062f"

    private val connectivityNotProvenFa = "\u0627\u062b\u0628\u0627\u062a \u0646\u0634\u062f\u0647"

    private val routeOpenClaimFa = "\u0645\u0633\u06cc\u0631 \u0628\u0627\u0632"

    private val keyRefusedClaimFa = "\u06a9\u0644\u06cc\u062f \u0631\u062f \u0634\u062f\u0647 \u0627\u0633\u062a"

    private val activeSanctionClaimFa = "\u062a\u062d\u0631\u06cc\u0645 \u0641\u0639\u0627\u0644"

    /** The mystery sentence W1 replaces; sliced off production's own no-text arm. */
    private val noTextMysteryFa = "\u0645\u062f\u0644 \u0628\u062f\u0648\u0646 \u0647\u06cc\u0686 \u0645\u062a\u0646 \u067e\u0627\u0633\u062e \u062f\u0627\u062f"

    // ================================================================
    // B-49, the retry half: a busy server is tried again, and the waits are the schedule's.
    // ================================================================

    /**
     * B-49 itself. Four of eight calls came back 503 and the app never posted twice; this is the case
     * that fails on the old code, and it fails on the count rather than on a promise in a comment.
     *
     * The owner's own number is several tries, so the round here is four waits: the server answers
     * busy four times and is posted to five times before it answers at all. The clock handed to the
     * loop always reads zero, so not one millisecond of real waiting happens and the four waits are
     * exactly what the fake sleeper recorded -- a wait taken off a clock would show up here as a
     * different list or as no list at all. The wall that ends a real turn is pinned separately, by
     * the two budgets, because with a frozen clock nothing here can reach them.
     */
    @Test
    fun aBusyFiftyThreeIsPostedAgainAndTheWaitsComeFromTheFakeNotTheClock() = runTest {
        var posts = 0
        val waits = mutableListOf<Long>()

        val answers = postWhileGoogleIsBusy(
            model = GeminiClient.DEFAULT_MODEL,
            carriesImage = false,
            sleep = { millis -> waits.add(millis) },
            clock = { 0L },
        ) {
            posts++
            if (posts < 5) {
                RawCall(code = 503, body = busyBody)
            } else {
                RawCall(code = 200, body = """{"candidates":[]}""")
            }
        }

        assertEquals("the busy server got one post and no second try -- this is B-49", 5, posts)
        assertEquals("the round is the five answers, in the order they arrived", 5, answers.size)
        assertEquals(
            "the waits are the fixed schedule: two, then four, eight and twelve seconds",
            listOf(2_000L, 4_000L, 8_000L, 12_000L),
            waits,
        )
        assertEquals(
            "what the user is told comes off the last answer, not off the busy one",
            200,
            answers.last().code,
        )
    }

    /**
     * The half that keeps the fix from becoming "wait forever": a server that never stops being busy ends
     * the round at five posts and hands the busy answer on, so the turn fails honestly instead of
     * hanging. The clock is frozen here, so what ends the round is the try count and nothing else.
     * Raising `BUSY_RETRY_MAX_RETRIES`, or dropping the cap test, reddens this.
     */
    @Test
    fun aServerThatStaysBusyEndsTheRoundInsteadOfHangingTheTurn() = runTest {
        var posts = 0
        val waits = mutableListOf<Long>()

        val answers = postWhileGoogleIsBusy(
            model = GeminiClient.DEFAULT_MODEL,
            carriesImage = false,
            sleep = { millis -> waits.add(millis) },
            clock = { 0L },
        ) {
            posts++
            RawCall(code = 503, body = busyBody)
        }

        assertEquals("one turn may post five times at most: the first try and four retries", 5, posts)
        assertEquals(
            "the round stops after the whole schedule, in order",
            listOf(2_000L, 4_000L, 8_000L, 12_000L),
            waits,
        )
        assertEquals("the round ended on a different answer than the one the user gets", 503, answers.last().code)
    }

    /**
     * `Retry-After` is obeyed when Google writes it, and never past thirty seconds: an instruction that
     * outlasts the turn is not a wait the user agreed to. A header that is an HTTP date, a word, or a
     * negative number is no instruction at all, and the fixed schedule stands in its place.
     */
    @Test
    fun aRetryAfterHeaderIsObeyedButNeverPastThirtySeconds() {
        assertEquals(
            "a five second instruction is taken as written",
            5_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 0, 0L, 5L, carriesImage = false),
        )
        assertEquals(
            "an instruction longer than any budget here is clamped, not obeyed",
            30_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 0, 0L, 120L, carriesImage = true),
        )
        assertEquals(
            "an HTTP-date header is not a number, so the schedule is not overridden by a guess",
            2_000L,
            busyRetryWaitMillis(
                503,
                busyBody,
                GeminiClient.DEFAULT_MODEL,
                0,
                0L,
                retryAfterSecondsOf("Wed, 21 Oct 2026 07:28:00 GMT"),
                carriesImage = false,
            ),
        )
        assertNull("a negative instruction is no wait", retryAfterSecondsOf("-3"))
        assertNull("an absent header is no wait", retryAfterSecondsOf(null))
    }

    /**
     * The two walls, measured rather than described: fifteen seconds of waiting for a text turn, thirty
     * for a receipt scan, which already holds the longer socket budget of T-30. The wait that stops a
     * chat turn is not the wait that stops a scan -- it is the same wait asked of a lane that has
     * already spent more of its wall -- and that is the difference between a chat that answers and a
     * scan that hangs.
     *
     * Read off `busyRetryWaitMillis` as it is written: a wait is refused only when elapsed + wait runs
     * *past* the lane's wall, so a wait that lands exactly on the wall still goes. The fourth wait is
     * twelve seconds, and that is what the two lanes disagree about.
     */
    @Test
    fun aTextTurnStopsWaitingAtFifteenSecondsAndAReceiptScanAtThirty() {
        assertEquals("the budgets are the register's, and the scan gets the longer one",
            15_000L, BUSY_RETRY_BUDGET_TEXT_MILLIS)
        assertEquals("a receipt scan may wait thirty seconds, not fifteen",
            30_000L, BUSY_RETRY_BUDGET_VISION_MILLIS)
        assertEquals(
            "the first wait still fits a chat turn that has already spent thirteen of its fifteen",
            2_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 0, 13_000L, null, carriesImage = false),
        )
        assertNull(
            "four more seconds past thirteen would put a chat turn over its own wall",
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 1, 13_000L, null, carriesImage = false),
        )
        assertEquals(
            "the same four seconds fit the scan's lane, and the scan is the turn measured at 40s of answering",
            4_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 1, 13_000L, null, carriesImage = true),
        )
        assertEquals(
            "and the twelve-second wait still fits a chat turn that has spent only three so far",
            12_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 3, 3_000L, null, carriesImage = false),
        )
        assertNull(
            "but it does not fit a scan that has already spent nineteen of its thirty",
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 3, 19_000L, null, carriesImage = true),
        )
    }

    /**
     * The order the brief asks for, and the reason it is written into the policy rather than left to the
     * caller: an id Google says it does not have is answered with another id, never with a wait spent on
     * the same dead one. Both questions are asked of the same body, so a 404 or a naming 403 has to leave
     * [busyRetryWaitMillis] with nothing scheduled while [isModelUnavailableResponse] still says yes.
     */
    @Test
    fun anIdGoogleSaysItDoesNotHaveIsSwappedAndNeverWaitedOn() {
        assertTrue(
            "the swap question no longer recognises the refusal it was written for",
            isModelUnavailableResponse(404, notFoundBody, GeminiClient.DEFAULT_MODEL),
        )
        assertNull(
            "a 404 burned a place in the wait budget",
            busyRetryWaitMillis(404, notFoundBody, GeminiClient.DEFAULT_MODEL, 0, 0L, null, carriesImage = false),
        )
        assertTrue(
            "a 403 naming the id is still a model problem",
            isModelUnavailableResponse(403, modelRefusalBody, GeminiClient.DEFAULT_MODEL),
        )
        assertNull(
            "and it waited instead of being swapped",
            busyRetryWaitMillis(403, modelRefusalBody, GeminiClient.DEFAULT_MODEL, 0, 0L, null, carriesImage = false),
        )
        assertFalse(
            "a busy answer is read as a model problem, so it costs a discovery round trip",
            isModelUnavailableResponse(503, busyBody, GeminiClient.DEFAULT_MODEL),
        )
    }

    /**
     * The laundering gate. A page about the caller's region must never read as "just busy": that would
     * spend a wait budget on a block and then tell the user the servers were the problem, which is B-45's
     * complaint wearing B-49's clothes. 429, 500 and 503 are the only codes here, and a 200 is none of them.
     */
    @Test
    fun aBlockIsNeverReadAsABusyServer() {
        assertTrue("the sanction fixture no longer names the caller's region", isGeoSanctionResponse(sanctionBody))
        assertFalse(
            "a geographic block is read as a busy server",
            isBusyServerError(503, sanctionBody),
        )
        assertNull(
            "and a block still gets a wait scheduled on it",
            busyRetryWaitMillis(503, sanctionBody, GeminiClient.DEFAULT_MODEL, 0, 0L, null, carriesImage = false),
        )
        assertTrue("the measured busy answer is busyness", isBusyServerError(503, busyBody))
        assertTrue("429 is a rate limit, which is the same class of no-answer", isBusyServerError(429, busyBody))
        assertTrue("500 is Google's own side of the bargain failing", isBusyServerError(500, busyBody))
        assertFalse("a 200 is never busy", isBusyServerError(200, busyBody))
        assertFalse("a 404 is a wrong id, not a full server", isBusyServerError(404, notFoundBody))
    }

    // ================================================================
    // B-49, the wording half: what reaches a Persian UI is one Persian sentence.
    // ================================================================

    /**
     * B-49's other face: the register's acceptance is that a 503 shows no raw English and no `apiMessage`.
     * Asserted from both ends -- the sentence must carry the promise the row was written with and the code
     * the user needs, and must not carry Google's line, the body's JSON, or the status word.
     */
    @Test
    fun aBusyAnswerSaysTheRegisterSentenceAndNoneOfGooglesEnglish() {
        val refusal = refusalSentenceFa(503, busyBody, attemptsLine)
        assertNotNull("a busy answer fell through to the branch that quotes Google's message", refusal)

        assertTrue("the promise the row was written with is not what the user is told", refusal!!.contains(busyPromiseFa))
        assertTrue(
            "the sentence does not open with the constant production builds it from",
            refusal!!.startsWith(BUSY_SERVERS_TRYING_AGAIN_FA),
        )
        assertTrue("the status code the user can repeat is gone", refusal!!.contains("503"))
        assertTrue("the ids tried are no longer named", refusal!!.contains(attemptsLine))
        assertFalse("Google's English reaches a Persian UI", refusal!!.contains("high demand"))
        assertFalse("the raw body is pasted under the code", refusal!!.contains("\"status\""))
        assertFalse("an HTML tag sits in the banner", refusal!!.contains("<"))
    }

    /**
     * The general form of the gate that used to fire for a 403 only: a body the Gemini API layer never
     * wrote contributes no words of its own to any banner. A documented error object is still allowed to
     * supply its own message, which is the half this row did not ask to take away.
     */
    @Test
    fun anAnswerTheApiLayerNeverWroteContributesNoWordsOfItsOwn() {
        val refusal = refusalSentenceFa(502, gatewayPage, attemptsLine)
        assertNotNull("a gateway page reached the branch that quotes the page", refusal)
        assertFalse("an HTML page is pasted into a Persian banner", refusal!!.contains("<"))
        assertFalse("Google's own sentence travels", refusal!!.contains("Bad Gateway"))
        assertTrue("the code the user needs is gone", refusal!!.contains("502"))
        assertEquals(
            "the shared edge-page sentence is not the one used here",
            geminiRefusalOutsideApiLayerFa(502, attemptsLine),
            refusal,
        )
        assertNull(
            "a documented API error object may still quote its own message",
            refusalSentenceFa(400, modelRefusalBody, attemptsLine),
        )
    }

    /**
     * A policy that no caller runs is how B-44 survived its own green suite, so the wiring is pinned by
     * name: the send goes through the retrying post and never to the socket directly, the answer path asks
     * this file's sentence builder before it quotes anything, and the loop's sleeper is the real `delay`
     * rather than something a test could be trusted to have replaced.
     */
    @Test
    fun theSentencesAndTheLoopHereAreTheOnesProductionRuns() {
        val client = codeOf("data/network/GeminiClient.kt")
        val send = bodyOf("data/network/GeminiClient.kt", "suspend fun generateResponse(")
        val interpret = bodyOf("data/network/GeminiClient.kt", "private fun interpret(")

        assertTrue("a busy server is answered once and never posted to again", send.contains("postGenerateRetrying("))
        assertFalse("the send reaches the socket directly, so the loop is bypassed", send.contains("postGenerate(apiKey"))
        assertTrue("the loop is not the one that takes an injected wait", client.contains("postWhileGoogleIsBusy("))
        assertTrue(
            "production's wait is no longer a real sleep, so the turn could not be bounded",
            client.contains("sleep = { millis -> delay(millis) }"),
        )
        assertTrue(
            "interpret quotes Google's body again instead of asking which sentence this answer deserves",
            interpret.contains("refusalSentenceFa(code, body, attempts)"),
        )
        assertTrue(
            "the raw body is handed to apiMessage again, whatever it turns out to be",
            interpret.contains("if (isGeminiApiJsonErrorBody(body)) body.take(240) else \"\""),
        )

        val refusal = bodyOf("data/network/GeminiClient.kt", "fun refusalSentenceFa(")
        assertTrue(
            "the busy sentence is not built by the function that decides the sentence",
            refusal.contains("busyServersFa(code, attempts)"),
        )
        assertTrue(
            "an answer from outside the API layer is not routed to the shared sentence",
            refusal.contains("geminiRefusalOutsideApiLayerFa(code, attempts)"),
        )
    }

    /**
     * The sanction gate still runs first, in the one place that decides what an answer means. Move
     * `isGeoSanctionResponse` below the refusal and a block starts reading as busyness on the screen.
     */
    @Test
    fun aSanctionIsStillSaidBeforeAnythingIsCalledBusy() {
        val interpret = bodyOf("data/network/GeminiClient.kt", "private fun interpret(")
        val sanction = interpret.indexOf("isGeoSanctionResponse(body)")
        val refusal = interpret.indexOf("refusalSentenceFa(code, body, attempts)")

        assertTrue("the geographic block is no longer named in the answer path", sanction >= 0)
        assertTrue("busyness is decided before the block, which is how a sanction hides behind a retry", sanction < refusal)
    }

    // ================================================================
    // B-42 -- the no-tunnel case has to tell the user what to do.
    // ================================================================

    /**
     * B-42 itself. The measured case was Google's door answering 403 for this address while the owner's
     * own tunnel was down, and the banner said the reason could not be determined. The sentence now names
     * what was seen and the one action the measurement supports -- and still refuses the three conclusions
     * a body like this cannot prove, which is what the guards in `GeminiProbeHonestyTest` exist for.
     */
    @Test
    fun theNoTunnelRefusalNamesTheOneThingTheUserCanStillDo() {
        val sentence = geminiRefusalOutsideApiLayerFa(403, "witness: body is not JSON")

        assertTrue("the sentence no longer says what was measured about this address", sentence.contains(ipRefusalSeenFa))
        assertTrue("the sentence gives the user nothing to do", sentence.contains(tunnelActionFa))
        assertTrue("the sentence stopped saying where the answer did not come from", sentence.contains(notFromApiLayerFa))
        assertTrue(
            "the connectivity disclaimer the honesty rule depends on is gone",
            sentence.contains(connectivityNotProvenFa),
        )
        assertFalse(
            "it still ends at what could not be determined, which is the defect the row was filed for",
            sentence.contains(causeUndeterminedFa),
        )
        assertFalse("the refusal claims an open route", sentence.contains(routeOpenClaimFa))
        assertFalse("the refusal claims a refused key", sentence.contains(keyRefusedClaimFa))
        assertFalse("the refusal claims an active sanction", sentence.contains(activeSanctionClaimFa))
    }

    /**
     * One sentence, both call sites, unchanged shape: the refusal still puts the witness in the first
     * parenthesis pair, so the probe's banner and the chat's banner cannot drift into two different
     * promises about the same body. Flattening the `($detail)` slot reddens this.
     */
    @Test
    fun theRefusalStillCarriesItsWitnessInTheSameSlot() {
        val detail = "measured latency 873ms"
        val sentence = geminiRefusalOutsideApiLayerFa(403, detail)

        assertTrue("the witness is no longer handed to the sentence", sentence.contains(detail))
        assertEquals("the sentence grew a second parenthesis pair", 1, sentence.count { it == '(' })
        assertTrue(
            "the code the user reads is gone",
            sentence.startsWith(geminiRefusalOutsideApiLayerFa(403, "").substringBefore("(")),
        )
    }

    // ================================================================
    // W1 -- the ceiling is named even when Google sends no text at all.
    // ================================================================

    /**
     * W1. Both measured spellings, in either case and around whitespace, draw the sentence the scanner
     * already has for a half answer -- compared against [ReceiptVisionScanner.truncatedAnswerProblemFa]
     * rather than a copy, so there is one ceiling wording in this app. A reason that means the body
     * arrived whole, or no reason at all, draws nothing from here.
     */
    @Test
    fun anAnswerWithNoTextAtAllStillNamesTheTokenCeiling() {
        for (reason in listOf("LENGTH", "MAX_TOKENS", "length", "  MAX_TOKENS  ")) {
            val sentence = noTextCeilingSentenceFa(reason)
            assertNotNull("no text under $reason named no ceiling", sentence)
            assertEquals(
                "the no-text case does not reuse the scanner's own ceiling sentence for $reason",
                ReceiptVisionScanner.truncatedAnswerProblemFa(reason.trim()),
                sentence,
            )
            assertTrue(
                "the reason Google wrote is not carried into the sentence",
                sentence!!.contains(reason.trim()),
            )
        }
        assertNull("STOP means the body arrived whole, so no ceiling may be claimed", noTextCeilingSentenceFa("STOP"))
        assertNull("a safety block is not the token ceiling", noTextCeilingSentenceFa("SAFETY"))
        assertNull("a reason Google never gave is not a ceiling", noTextCeilingSentenceFa(null))
        assertNull("an empty reason is not a ceiling", noTextCeilingSentenceFa(""))
    }

    /**
     * The sentence that is replaced, named: the ceiling's words are not the bare "the model answered with
     * no text" line, which is the fall-through W1 was filed for.
     */
    @Test
    fun theCeilingSentenceIsNotTheMysterySentence() {
        val sentence = noTextCeilingSentenceFa("MAX_TOKENS")
        assertNotNull("there is no ceiling sentence to compare", sentence)
        assertFalse("the no-text mystery line is still what the user reads", sentence!!.contains(noTextMysteryFa))
        assertTrue(
            "the ceiling sentence names the reason instead of the mystery",
            sentence.contains("MAX_TOKENS"),
        )
    }

    /**
     * The other side of the same branch: an answer the ceiling cut mid-body is not "no text". A half body
     * still reaches the scanner as text, because B-44's whole point was that a cut answer carries an amount
     * the model read correctly. Blank parts and a missing candidate are the no-text case.
     */
    @Test
    fun aHalfAnswerIsStillAnAnswerTheScannerGets() {
        val cut = GeminiCandidate(
            content = GeminiCandidateContent(parts = listOf(GeminiResponsePart(text = cutJson)), role = "model"),
            finishReason = "MAX_TOKENS",
        )
        assertEquals("a body the ceiling ate is thrown away instead of handed over", cutJson, visibleTextOf(cut))
        assertTrue(
            "the half answer is read as no answer at all",
            visibleTextOf(cut) != null && noTextCeilingSentenceFa(cut.finishReason) != null,
        )
        assertNull("no candidate is no text", visibleTextOf(null))
        assertNull(
            "a candidate with no content is no text",
            visibleTextOf(GeminiCandidate(content = null, finishReason = "LENGTH")),
        )
        assertNull(
            "whitespace is not an answer",
            visibleTextOf(
                GeminiCandidate(
                    content = GeminiCandidateContent(parts = listOf(GeminiResponsePart(text = "   ")), role = "model"),
                    finishReason = "STOP",
                ),
            ),
        )
    }

    /**
     * The branch is only reached when the answer really had no text, so the fix cannot cost the scanner its
     * half bodies. This is the pin that reddens when `text` is forced to null in `GeminiClient.interpret`:
     * the extraction disappears from the answer path, and the arm that names the ceiling would then be the
     * only arm anything ever takes.
     */
    @Test
    fun theCeilingSentenceIsAskedOnlyAfterTheAnswerIsFoundToHaveNoText() {
        val interpret = bodyOf("data/network/GeminiClient.kt", "private fun interpret(")
        val extracted = interpret.indexOf("val text = visibleTextOf(candidates?.firstOrNull())")
        val asked = interpret.indexOf("val ceilingSentence = noTextCeilingSentenceFa(finishReason)")
        val branched = interpret.indexOf("ceilingSentence != null -> ceilingSentence")
        val mystery = interpret.indexOf("finishReason != null ->")

        assertTrue("the text is no longer extracted by the function that decides whether there was any", extracted >= 0)
        assertTrue("the ceiling is never asked about in the answer path", asked >= 0)
        assertTrue("the ceiling is asked before the text is known, so a half answer loses its body", extracted < asked)
        assertTrue("the no-text branch never consults the ceiling sentence", branched >= 0)
        assertTrue("a truncation reason still falls through to the mystery sentence", branched < mystery)
        assertTrue(
            "the reason is still taken off the candidate before any of this",
            interpret.contains("?.finishReason") && interpret.contains("finishReason = finishReason"),
        )
    }

    // ---- helpers, mirroring the style of the source-reading guards in this suite ----------------

    /**
     * The body of one production function, comment lines dropped and braces matched, so no promise here can
     * be satisfied by the prose that describes it.
     */
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match could " +
                "be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        assertTrue("no $signature in $relativePath", start >= 0)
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

    /** A production source file with its comment lines dropped. */
    private fun codeOf(relativePath: String): String = sourceOf(relativePath).readText().lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    /**
     * One production source file, tried from the module directory Gradle runs a test task in and from the
     * repository root. A path that resolves to nothing throws rather than returning an empty string, or a
     * source check would pass by reading nothing.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} -- this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
