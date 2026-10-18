package com.rialkhan.app.data.network

import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's ask this round: a server that is only busy is worth trying again several times, while a
 * key whose own quota has run out is not, and the second case has to reach the user as its own
 * sentence carrying the date Google named.
 *
 * The hard part is that both arrive as a 429, so the two were one thing to this client until now: one
 * retry loop, two attempts, and a generic refusal at the end. The rules live in `GeminiQuotaAnswers.kt`
 * -- [classifyGeminiAnswer], [quotaFinishedOf], [quotaResumeMillisOf], [quotaFinishedFa] -- and the loop
 * they steer is the one that already existed, [postWhileGoogleIsBusy].
 *
 * The quota fixtures are Google's DOCUMENTED error format, not answers captured from this app: no quota
 * exhaustion has been seen on the owner's handset, so nothing here may be read as a measurement. The
 * busy fixture is likewise Google's own "we are busy" 503, which is measured on the handset.
 *
 * No Persian is typed into this file. The wording is compared against the constants production builds
 * the sentences from, and the date is compared against [PersianNumberUtil] -- the digit rule this repo
 * already owns -- so a reworded promise cannot hide behind a copy the test keeps agreeing with itself.
 *
 * Deliberate breaks, one per rule, and which case reddens:
 *  1. drop `!quotaFinishedOf(body)` from `isBusyServerError` --
 *     [aQuotaThatNamesADateIsNotABusyServerAndSaysTheDateGoogleGave],
 *     [aFinishedQuotaIsPostedOnceAndNeverWaitedOn] and [productionAsksTheQuotaReadingBeforeItCallsAnythingBusy]
 *     redden; the busy, rate-limit and budget cases stay green, because none of them carries a quota body;
 *  2. delete the quota arm of `refusalSentenceFa`, so a quota answer falls through to the branch that
 *     quotes Google's own English -- [aQuotaThatNamesADateIsNotABusyServerAndSaysTheDateGoogleGave],
 *     [aQuotaWithoutADateNamesNoDateOfItsOwn] and [productionAsksTheQuotaReadingBeforeItCallsAnythingBusy]
 *     redden, and every busy case stays green;
 *  3. make [quotaFinishedOf] answer true for every quota refusal, dropping the window check --
 *     [aRateLimitThatComesBackEveryMinuteStaysBusy] reddens alone: a per-minute rate limit would end the
 *     retry loop the owner asked to grow, while the dated quota and the measured 503 stay green;
 *  4. return `nowMillis + 86_400_000L` from [quotaResumeMillisOf] instead of null --
 *     [aQuotaWithoutADateNamesNoDateOfItsOwn] reddens on the invented date; the dated cases stay green,
 *     because a date Google wrote is still the one that comes back.
 *
 * Everything runs on a bare JVM: no socket, no Gradle, and no sleeping for real -- the loop takes its
 * waits as an argument.
 */
class GeminiQuotaVersusBusyTest {

    // ---- fixtures, Latin on purpose -------------------------------------------------------------

    /**
     * Google's documented exhausted-quota answer for a limit that comes back daily, with the reset
     * moment in the details' metadata. The date in it is the point of the whole round.
     */
    private val quotaWithDateBody =
        """{"error":{"code":429,"message":"Quota exceeded for quota metric 'Generate Content API requests per day' and limit 'Generate Content requests per day' of service 'generativelanguage.googleapis.com' for consumer 'project'.","status":"RESOURCE_EXHAUSTED","details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"subject":"projects/1234","description":"Quota exceeded for quota metric 'Generate Content API requests per day'"}]},{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"RATE_LIMIT_EXCEEDED","metadata":{"quotaLimit":"PerDay","quotaMetric":"Generate requests","quotaResetTime":"2026-10-19T00:00:00Z"}}]}}"""

    /** The same case with no moment anywhere in the body: the sentence must not make one up. */
    private val quotaWithoutDateBody =
        """{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details.","status":"RESOURCE_EXHAUSTED"}}"""

    /**
     * The other 429: the documented rate-limit answer for a per-minute window, with a `retryDelay` in
     * its details. It says the word "quota" and it must still be read as a busy server.
     */
    private val rateLimitBody =
        """{"error":{"code":429,"message":"Quota exceeded for quota metric 'Generate Content API requests per minute' and limit 'Generate Content requests per minute' of service 'generativelanguage.googleapis.com' for consumer 'project'.","status":"RESOURCE_EXHAUSTED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"RATE_LIMIT_EXCEEDED","metadata":{"quotaLimit":"PerMinute","quotaMetric":"Generate requests","retryDelay":"2s"}}]}}"""

    /** The measured busy answer from the handset: Google's own high-demand 503. */
    private val busyBody =
        """{"error":{"code":503,"message":"This model is currently experiencing high demand. Try again later.","status":"UNAVAILABLE"}}"""

    /** Stands in for the Persian attempts line; nothing here judges its wording. */
    private val attemptsLine = "models tried: gemini-2.5-flash"

    /** The date Google's own body names, as this repo writes a date for a person to read. */
    private val resetDateAsRead = PersianNumberUtil.toPersianDigits("2026-10-19")

    // ================================================================
    // Rule one: the two 429s are told apart from the body, quota first.
    // ================================================================

    /**
     * The distinguishing case, and the one that fails on the old code: a quota answer carries a spent
     * limit for the day and the reset moment Google wrote. It must not be called a busy server, and
     * the user must be told the date out of the body's own metadata.
     */
    @Test
    fun aQuotaThatNamesADateIsNotABusyServerAndSaysTheDateGoogleGave() {
        assertTrue("the spent-quota wording no longer reads as a spent limit", isGeminiQuotaRefusal(quotaWithDateBody))
        assertTrue("a daily limit is not read as a spent quota", quotaFinishedOf(quotaWithDateBody))
        assertFalse(
            "a key with nothing left in it is called a busy server, which is what the loop waits on",
            isBusyServerError(429, quotaWithDateBody),
        )

        val reading = classifyGeminiAnswer(429, quotaWithDateBody, nowMillis = 0L)
        assertTrue(
            "a finished quota is read as anything but a finished quota: $reading",
            reading is GeminiAnswerReading.QuotaFinished,
        )
        assertEquals(
            "the moment is not the one Google's own details carry",
            resetDateAsRead,
            quotaResumeDateFa((reading as GeminiAnswerReading.QuotaFinished).resumesAtMillis!!),
        )

        val sentence = refusalSentenceFa(429, quotaWithDateBody, attemptsLine)!!
        assertTrue("the sentence no longer says the quota is finished", sentence.contains(QUOTA_SPENT_FA))
        assertTrue("the date Google gave is not in the sentence", sentence.contains(resetDateAsRead))
        assertTrue("what the user may count on from that date is gone", sentence.contains(QUOTA_AFTER_DATE_FA))
        assertTrue("the code they can repeat to Google is gone", sentence.contains("429"))
        assertTrue("the ids tried are no longer named", sentence.contains(attemptsLine))
        assertFalse(
            "the user is told the servers were busy, which is the other case entirely",
            sentence.contains(BUSY_SERVERS_TRYING_AGAIN_FA),
        )
        assertFalse("the raw body is pasted under the code", sentence.contains("RESOURCE_EXHAUSTED"))
        assertFalse("a Latin date reaches a Persian screen", sentence.contains("2026-10-19"))
    }

    /**
     * The half of the rule that a guessed date would break: Google named no moment, so the sentence
     * says the quota is finished and stops. A date invented here would be a promise about the user's
     * own money.
     */
    @Test
    fun aQuotaWithoutADateNamesNoDateOfItsOwn() {
        assertTrue("the shorter documented quota answer is not read as a spent quota", quotaFinishedOf(quotaWithoutDateBody))
        assertNull(
            "a date is read out of a body that names none",
            quotaResumeMillisOf(quotaWithoutDateBody, nowMillis = 0L),
        )

        val reading = classifyGeminiAnswer(429, quotaWithoutDateBody, nowMillis = 0L)
        assertTrue("the quota is not read as a spent quota: $reading", reading is GeminiAnswerReading.QuotaFinished)
        assertNull(
            "a moment was made up",
            (reading as GeminiAnswerReading.QuotaFinished).resumesAtMillis,
        )

        val sentence = refusalSentenceFa(429, quotaWithoutDateBody, attemptsLine)!!
        assertTrue("the sentence no longer says the quota is finished", sentence.contains(QUOTA_SPENT_FA))
        assertTrue("the sentence does not say Google named no date", sentence.contains(QUOTA_NO_DATE_FA))
        assertFalse(
            "the joiner for a date is in a sentence that has no date",
            sentence.contains(QUOTA_UNTIL_DATE_FA),
        )
        assertFalse("a date appears from nowhere", sentence.contains(resetDateAsRead))
        assertFalse("Google's own English reaches the screen", sentence.contains("billing"))
    }

    /**
     * The other 429. It says "quota", it carries `RESOURCE_EXHAUSTED`, and it is still a rate limit
     * that clears by itself -- so it keeps the retry loop the owner asked to grow, and its own
     * `retryDelay` is read as an instant rather than as a date the user is told.
     */
    @Test
    fun aRateLimitThatComesBackEveryMinuteStaysBusy() {
        assertTrue(
            "the per-minute wording is no longer in the spent-quota register at all",
            isGeminiQuotaRefusal(rateLimitBody),
        )
        assertFalse("a limit that returns every minute ends the round", quotaFinishedOf(rateLimitBody))
        assertTrue("so the servers are still called busy", isBusyServerError(429, rateLimitBody))

        val reading = classifyGeminiAnswer(429, rateLimitBody, nowMillis = 0L)
        assertTrue("a per-minute rate limit is not a finished quota: $reading", reading is GeminiAnswerReading.ServerBusy)
        assertNotNull(
            "a rate limit gets no wait at all",
            busyRetryWaitMillis(429, rateLimitBody, GeminiClient.DEFAULT_MODEL, 0, 0L, null, carriesImage = false),
        )
        assertEquals(
            "the body is asked for its reading as a quota answer and is refused one",
            GeminiAnswerReading.ServerBusy,
            reading,
        )
    }

    // ================================================================
    // Rule two: the busy case really is tried several times, inside the lane budgets.
    // ================================================================

    /**
     * The owner's own number, as a measurement rather than a comment: more than two tries. A server
     * that never stops being busy ends the round at five posts with the four fixed waits, and the
     * waits come off the fake sleeper rather than off a clock.
     */
    @Test
    fun aBusyServerIsPostedAgainPastTwoTries() = runTest {
        var posts = 0
        val waits = mutableListOf<Long>()

        val answers = postWhileGoogleIsBusy(
            model = GeminiClient.DEFAULT_MODEL,
            carriesImage = true,
            sleep = { millis -> waits.add(millis) },
            clock = { 0L },
        ) {
            posts++
            RawCall(code = 503, body = busyBody)
        }

        assertEquals("the loop still stops, instead of waiting forever", 5, posts)
        assertEquals(
            "the waits are the grown schedule, not the old pair",
            listOf(2_000L, 4_000L, 8_000L, 12_000L),
            waits,
        )
        assertEquals("the round hands the last answer on", 503, answers.last().code)
    }

    /**
     * The other half: the growth is not "wait longer than the turn". The fourth wait only fits the
     * thirty-second scan lane, and the same wait is refused once the fifteen-second chat lane has
     * already spent fourteen of them -- which is what stops the loop, not the retry count.
     */
    @Test
    fun theThirdAndFourthTryAreScheduledAndTheLaneBudgetStopsThem() {
        assertEquals(
            "the third try is not scheduled, so the owner's ask for several tries is not met",
            4_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 1, 0L, null, carriesImage = true),
        )
        assertEquals(
            "the fourth try is not scheduled either",
            12_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 3, 0L, null, carriesImage = true),
        )
        assertNull(
            "twelve more seconds would put a chat turn over its own wall",
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 3, 14_000L, null, carriesImage = false),
        )
        assertEquals(
            "the same four waits still fit the scan's wall, which is the longer one",
            12_000L,
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, 3, 14_000L, null, carriesImage = true),
        )
        assertNull(
            "the lane budget is the only thing that may stop the round",
            busyRetryWaitMillis(503, busyBody, GeminiClient.DEFAULT_MODEL, BUSY_RETRY_MAX_RETRIES, 0L, null, carriesImage = true),
        )
    }

    // ================================================================
    // Rule three: a finished quota is posted once, and told apart, never waited on.
    // ================================================================

    /**
     * The rule that would be worth nothing if it existed only in a predicate: the loop itself. A key
     * with no quota left gets exactly one post, no wait at all, and the body comes back untouched so
     * the sentence can name the date Google wrote.
     */
    @Test
    fun aFinishedQuotaIsPostedOnceAndNeverWaitedOn() = runTest {
        var posts = 0
        val waits = mutableListOf<Long>()

        val answers = postWhileGoogleIsBusy(
            model = GeminiClient.DEFAULT_MODEL,
            carriesImage = true,
            sleep = { millis -> waits.add(millis) },
            clock = { 0L },
        ) {
            posts++
            RawCall(code = 429, body = quotaWithDateBody)
        }

        assertEquals("a spent quota was posted again, which no wait could have helped", 1, posts)
        assertEquals("a spent quota spent the lane's wait budget", listOf<Long>(), waits)
        assertNull(
            "a wait is scheduled on a spent quota",
            busyRetryWaitMillis(429, quotaWithDateBody, GeminiClient.DEFAULT_MODEL, 0, 0L, null, carriesImage = true),
        )
        assertEquals("the body is not rewritten on the way out", quotaWithDateBody, answers.last().body)
    }

    /**
     * Wiring, pinned by name, because a policy nobody calls is how this bug survived its own green
     * suite: the busy predicate consults the quota reading, and the sentence chooser asks the quota
     * arm first. Put the busy arm first and a 429 quota answer is reported as a busy server.
     *
     * The busy predicate is read as a whole declaration and not as a brace-matched body: it is written
     * as one `=` expression and owns no brace, so a body reader would match the brace of the next
     * function along and quietly judge a different piece of production than the one named here.
     */
    @Test
    fun productionAsksTheQuotaReadingBeforeItCallsAnythingBusy() {
        val busy = declarationOf("data/network/GeminiClient.kt", "fun isBusyServerError(")
        val refusal = bodyOf("data/network/GeminiClient.kt", "fun refusalSentenceFa(")

        assertTrue("the busy predicate no longer refuses a spent quota", busy.contains("!quotaFinishedOf(body)"))
        assertTrue("the sentence chooser never asks about a spent quota", refusal.contains("quotaFinishedOf(body)"))
        assertTrue(
            "the quota is asked after busyness, so a 429 quota answer is called a busy server",
            refusal.indexOf("quotaFinishedOf(body)") < refusal.indexOf("isBusyServerError(code, body)"),
        )
        assertTrue(
            "the quota sentence is not the one the user is given",
            refusal.contains("quotaFinishedFa(code, body, attempts, System.currentTimeMillis())"),
        )
    }

    /**
     * The date comes off Google's body and off nothing else. A `quotaResetTime` in the details wins,
     * a bare timestamp printed in the body is the next thing read, and the relative `retryDelay` of
     * the rate-limit shape is only ever turned into a moment against the clock the caller handed in.
     */
    @Test
    fun theDateIsGooglesOwnAndNeverAGuess() {
        assertEquals(
            "the reset time in the details is not the moment that is used",
            resetDateAsRead,
            quotaResumeDateFa(quotaResumeMillisOf(quotaWithDateBody, nowMillis = 0L)!!),
        )
        assertEquals(
            "the same document read through the bare-timestamp shape gives the same day",
            resetDateAsRead,
            quotaResumeDateFa(isoInstantMillisOf("2026-10-19T00:00:00Z")!!),
        )
        assertEquals(
            "a relative instruction is measured from the clock the caller gave, not from anywhere else",
            2_000L,
            quotaResumeMillisOf(rateLimitBody, nowMillis = 0L),
        )
        assertNull(
            "a text that is not a timestamp is no moment",
            isoInstantMillisOf("tomorrow, probably"),
        )
    }

    // ---- helpers, mirroring the style of the source-reading guards in this suite ----------------

    /** The body of one production function, comment lines dropped and braces matched. */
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

    /**
     * A declaration that owns no brace of its own -- one written as a single `=` expression -- has to be
     * read up to the blank line that ends it, because brace matching from a brace it does not have lands
     * in the next function's body and then judges that code under this function's name.
     */
    private fun declarationOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one declaration, or the first match " +
                "could be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        assertTrue("no $signature in $relativePath", start >= 0)
        val end = code.indexOf("\n\n", start)
        return code.substring(start, if (end < 0) code.length else end)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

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