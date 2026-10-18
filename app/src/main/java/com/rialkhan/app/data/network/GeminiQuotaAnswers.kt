package com.rialkhan.app.data.network

import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

// ---------------------------------------------------------------------------
// A busy server and a spent quota both arrive as a 429, and they mean opposite things to the
// person holding the phone: one is worth waiting out, the other is the user's own key out of
// budget until a moment Google names. This file holds the reading of an answer and nothing else --
// no socket, no clock of its own, so a test can hand it a body and read what the user would see.
// ---------------------------------------------------------------------------

/**
 * What one answer means, once its status and its body are read together.
 */
sealed class GeminiAnswerReading {

    /**
     * The user's own key has spent a limit, and waiting longer does not bring it back.
     * [resumesAtMillis] is the moment Google named, or null when it named none -- a date is never
     * invented here, so the sentence without one says only that the quota is finished.
     */
    data class QuotaFinished(val resumesAtMillis: Long?) : GeminiAnswerReading()

    /** 429/500/503 outside the two cases above: worth another post, inside the lane's budget. */
    object ServerBusy : GeminiAnswerReading()

    /** Anything else: a model problem, a refused key, a block, a gateway page, a 200. */
    object Other : GeminiAnswerReading()
}

/**
 * Pure: the one place an answer is sorted, and the order is the whole point -- a finished quota is
 * asked first, because it usually wears the 429 that means "busy", and answering "the servers are
 * busy" about a key with nothing left in it would spend the lane's budget on a wait that cannot
 * help and then tell the user the wrong reason. [nowMillis] is the caller's clock and is only ever
 * used to turn a relative retry instruction into a moment; no clock is read inside.
 */
fun classifyGeminiAnswer(code: Int?, body: String, nowMillis: Long): GeminiAnswerReading {
    if (quotaFinishedOf(body)) return GeminiAnswerReading.QuotaFinished(quotaResumeMillisOf(body, nowMillis))
    if (code != null && isBusyServerError(code, body)) return GeminiAnswerReading.ServerBusy
    return GeminiAnswerReading.Other
}

/**
 * Whether this body says the user's own key has spent a limit, as opposed to a server that is only
 * busy or a rate limit that will clear on its own.
 *
 * The two shapes this matches are Google's documented error format for a quota failure, NOT an
 * answer captured from this app -- no quota exhaustion has been seen from the owner's handset yet,
 * so the wording below is Google's own and is the whole of the evidence:
 *
 * ```
 * {
 *   "error": {
 *     "code": 429,
 *     "message": "Quota exceeded for quota metric 'Generate Content API requests per day' and limit 'Generate Content requests per day' of service 'generativelanguage.googleapis.com' for consumer 'project'.",
 *     "status": "RESOURCE_EXHAUSTED",
 *     "details": [
 *       { "@type": "type.googleapis.com/google.rpc.QuotaFailure",
 *         "violations": [ { "subject": "...", "description": "Quota exceeded ..." } ] },
 *       { "@type": "type.googleapis.com/google.rpc.RetryInfo",
 *         "retryDelay": "3s" },
 *       { "@type": "type.googleapis.com/google.rpc.ErrorInfo",
 *         "reason": "RATE_LIMIT_EXCEEDED",
 *         "metadata": { "quotaLimit": "PerDay", "quotaMetric": "Generate requests", "quotaResetTime": "2026-10-19T00:00:00Z" } }
 *     ]
 *   }
 * }
 * ```
 *
 * and the shorter documented one:
 * `{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details.","status":"RESOURCE_EXHAUSTED"}}`
 *
 * The spent-quota wording is [isGeminiQuotaRefusal]'s, which this app already has, so the two do not
 * drift apart. The one judgement added here is the window: a limit that comes back every minute or
 * every second is a server under load and stays retryable, so only a limit for a longer period -- a
 * day, an hour, a month, the plan itself -- ends the round.
 */
fun quotaFinishedOf(body: String): Boolean {
    if (!isGeminiQuotaRefusal(body)) return false
    val lower = body.lowercase()
    val spentInAWindow = quotaSpendingWindowPhrases.any { lower.contains(it) }
    if (spentInAWindow) return true
    // A body that names only a per-minute/per-second window is a rate limit, whatever word it used
    // for it, and it is the busy case this file exists to keep apart from a spent quota.
    return quotaRateWindowPhrases.none { lower.contains(it) }
}

/** The windows that come back on their own within the turn; these are not a spent quota. */
private val quotaRateWindowPhrases = listOf(
    "per minute",
    "per_minute",
    "per second",
    "per_second",
    "rate limit",
    "rate_limit",
)

/** The windows a user has to wait out, and the billing words Google's own message uses. */
private val quotaSpendingWindowPhrases = listOf(
    "per day",
    "per_day",
    "per hour",
    "per_hour",
    "per week",
    "per month",
    "daily",
    "hourly",
    "monthly",
    "per project",
    "per key",
    "billing",
    "plan",
)

private val quotaResetMillisRegex = Regex("\"quotaResetTimeMilliseconds\"\\s*:\\s*\"?(\\d{10,})\"?")
private val quotaResetIsoRegex = Regex("\"quotaResetTime\"\\s*:\\s*\"([^\"]+)\"")
private val retryDelaySecondsRegex = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+(?:\\.\\d+)?)s\"")
private val printedIsoInstantRegex = Regex("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?Z)")

/**
 * Pure: the moment the quota comes back, or null when Google named none. Read in the order the
 * documented details offer it -- an absolute reset time first, then a timestamp printed anywhere in
 * the body, and only last a relative retry instruction, which is turned into a moment with the
 * caller's own [nowMillis]. Nothing here guesses a window length of its own.
 */
fun quotaResumeMillisOf(body: String, nowMillis: Long): Long? {
    quotaResetMillisRegex.find(body)?.let { match ->
        match.groupValues[1].toLongOrNull()?.let { return it }
    }
    quotaResetIsoRegex.find(body)?.let { match ->
        isoInstantMillisOf(match.groupValues[1])?.let { return it }
    }
    printedIsoInstantRegex.find(body)?.let { match ->
        isoInstantMillisOf(match.groupValues[1])?.let { return it }
    }
    retryDelaySecondsRegex.find(body)?.let { match ->
        match.groupValues[1].toDoubleOrNull()?.let { seconds ->
            return nowMillis + (seconds * 1_000L).toLong()
        }
    }
    return null
}

/**
 * An RFC 3339 timestamp off a Google body, as milliseconds since the epoch, or null when the text
 * is not one. `java.time` is deliberately not used: no desugaring question is worth a date this
 * app may not be able to print.
 */
fun isoInstantMillisOf(text: String): Long? {
    val match = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})").find(text) ?: return null
    val parts = match.destructured
    return try {
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                parts.component1().toInt(),
                parts.component2().toInt() - 1,
                parts.component3().toInt(),
                parts.component4().toInt(),
                parts.component5().toInt(),
                parts.component6().toInt(),
            )
        }.timeInMillis
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * The date as the user reads it: Google's own moment, in Persian digits, in UTC because that is the
 * zone the documented timestamps are written in. No calendar is converted here -- this repo has no
 * Jalali converter, and inventing one in this file would be a second date rule in the app.
 */
fun quotaResumeDateFa(resumesAtMillis: Long): String {
    val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = resumesAtMillis }
    val written = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
    )
    // `toPersianDisplay` and not the raw digit converter: this repo routes every number the user
    // reads through the display funnel on purpose, so a date that ever grows a separator cannot
    // escape the rule that decides how digits are shown. A `YYYY-MM-DD` date carries no separator
    // the funnel would change, so the printed string is identical either way.
    return PersianNumberUtil.toPersianDisplay(written)
}

/** «your quota is finished» -- the owner's own words for the case, carried as codepoints. */
const val QUOTA_SPENT_FA = "\u0633\u0647\u0645\u06cc\u0647 \u0634\u0645\u0627 \u062a\u0645\u0627\u0645 \u0634\u062f\u0647"

/** The joiner that puts the date Google gave into that sentence, spaces included. */
const val QUOTA_UNTIL_DATE_FA = " \u062a\u0627 \u062a\u0627\u0631\u06cc\u062e "

/** What the user may count on from that date on. */
const val QUOTA_AFTER_DATE_FA = "\u060c \u0627\u0632 \u0622\u0646 \u067e\u0633 \u0645\u06cc\u200c\u062a\u0648\u0627\u0646\u06cc\u062f \u062f\u0648\u0628\u0627\u0631\u0647 \u0627\u0632 \u0642\u0627\u0628\u0644\u06cc\u062a\u200c\u0647\u0627\u06cc \u0628\u0631\u0646\u0627\u0645\u0647 \u0627\u0633\u062a\u0641\u0627\u062f\u0647 \u06a9\u0646\u06cc\u062f"

/** Used when Google named no date at all: the quota is finished, and no moment is invented. */
const val QUOTA_NO_DATE_FA = "\u061b \u062a\u0627\u0631\u06cc\u062e \u0628\u0627\u0632\u06af\u0634\u062a \u0633\u0647\u0645\u06cc\u0647 \u0631\u0627 \u06af\u0648\u06af\u0644 \u0627\u0639\u0644\u0627\u0645 \u0646\u06a9\u0631\u062f\u0647 \u0627\u0633\u062a."

/**
 * The one sentence a finished quota may produce. With a date from Google it names that date; without
 * one it says the quota is finished and stops, because a made-up date would be a promise about the
 * user's own money. The code and the attempts line are carried exactly as [busyServersFa] carries
 * them, so the two sentences about this call differ in the reason and in nothing else.
 */
fun quotaFinishedFa(code: Int, body: String, attempts: String, nowMillis: Long): String {
    val resumeAt = quotaResumeMillisOf(body, nowMillis)
    val sentence = if (resumeAt == null) {
        "$QUOTA_SPENT_FA$QUOTA_NO_DATE_FA"
    } else {
        "$QUOTA_SPENT_FA$QUOTA_UNTIL_DATE_FA${quotaResumeDateFa(resumeAt)}$QUOTA_AFTER_DATE_FA"
    }
    return "$sentence ($BUSY_CODE_LABEL_FA$code) — $attempts"
}