package com.rialkhan.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** The documented Gemini model-list endpoint used for the live sanction probe. */
const val GEMINI_PROBE_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"

/**
 * Google accepts the key in this header. The `?key=` query form is deliberately not used anywhere:
 * a query string is copied verbatim into proxy and V2Ray/Clash access logs and into history.
 */
const val GEMINI_API_KEY_HEADER = "x-goog-api-key"

/**
 * TEST_PLAN.md §3.1 — decides whether an HTTP 403 body is a geographic sanction.
 *
 * `PERMISSION_DENIED` on its own is ambiguous: Google returns it for an invalid key too, and
 * reporting that as a sanction would show a red box on a working connection. A sanction needs the
 * place word to be used *about* the caller, so the fallback below demands a possessive phrase.
 * A bare "location" is not enough: Google's own resource names (`projects/p/locations/global/…`)
 * mention a location in every model-not-found message.
 *
 * The mirror-image rule lives in [isGeminiCredentialRefusal]: the *absence* of region wording proves
 * nothing either, because the refusal page Google's edge writes — not the Gemini API — carries none.
 */
fun isGeoSanctionResponse(body: String): Boolean {
    val lower = body.lowercase()
    val explicitMarkers = listOf(
        "user location is not supported",
        "location is not supported",
        "location not supported",
        "geoblocked",
        "geo-blocked",
        "geo_blocked",
        "geo blocked",
        "not available in your country",
        "region is not supported",
        "access denied for this region",
        "sanctioned",
        "embargo",
    )
    if (explicitMarkers.any { lower.contains(it) }) return true
    val aimedAtTheCaller = listOf(
        "your location",
        "your country",
        "your region",
        "this country",
        "this region",
        "this location",
        "from your ip",
        "geograph",
    )
    return lower.contains("permission_denied") && aimedAtTheCaller.any { lower.contains(it) }
}

/**
 * TEST_PLAN.md §3.1 — JSON-ness is read from the shape of the body, never from the absence of a
 * word. Google's edge/Snife refusal page is HTML, so it cannot be an answer from the API layer;
 * only a body shaped like the documented `{"error":{…}}` object can be read as one.
 */
fun isGeminiApiJsonErrorBody(body: String): Boolean {
    val trimmed = body.trim()
    return trimmed.startsWith("{") && trimmed.contains("\"error\"", ignoreCase = true)
}

private val documentedCredentialStatus =
    Regex("\"status\"\\s*:\\s*\"(PERMISSION_DENIED|UNAUTHENTICATED)\"", RegexOption.IGNORE_CASE)

private val documentedCredentialMessage =
    Regex("\"message\"\\s*:\\s*\"\\s*[^\"]", RegexOption.IGNORE_CASE)

/**
 * The only 403 body from which "the route is open and just the key was refused" may be concluded:
 * a documented Gemini/Google API JSON error that names a credential problem, or one whose
 * `error.status` refuses the caller alongside a real `error.message`. Region wording disqualifies
 * it (that is the other bucket), and an HTML, empty or garbage body never reaches either claim.
 *
 * "quota" can never earn this claim: a body [isGeminiQuotaRefusal] already reads as a spent limit
 * is refused here on its own, so the honest answer does not depend on the order the two are asked
 * in. Google's quota answer names the key only to blame it for having spent too much — `Quota
 * exceeded for this API key` is a refused REQUEST, and the key quoted in that sentence is the valid
 * one. See [isGeminiQuotaRefusal].
 */
fun isGeminiCredentialRefusal(body: String): Boolean {
    if (!isGeminiApiJsonErrorBody(body)) return false
    if (isGeoSanctionResponse(body)) return false
    if (isGeminiQuotaRefusal(body)) return false
    val lower = body.lowercase()
    val namedReasons = listOf(
        "api_key_invalid",
        "api_key_not_valid",
        "api key not valid",
        "api key is not valid",
        "api key invalid",
        "invalid api key",
    )
    if (namedReasons.any { lower.contains(it) }) return true
    val mentionsTheKey = lower.contains("api key") || lower.contains("api_key")
    val refusalAboutTheKey = listOf("permission", "denied", "not valid", "invalid")
    if (mentionsTheKey && refusalAboutTheKey.any { lower.contains(it) }) return true
    return documentedCredentialStatus.containsMatchIn(body) &&
        documentedCredentialMessage.containsMatchIn(body)
}

/**
 * A documented Gemini/Google API error that refuses the request because a limit on that key was
 * reached, not because the key is bad. Google's own wording is `Quota exceeded for this API key`
 * under status `RESOURCE_EXHAUSTED`, where the key is named only to say it spent too much.
 *
 * This is asked before [isGeminiCredentialRefusal] on purpose and is never merged into it: the
 * key-refusal bucket answers "the route is open and only the key was rejected", which is false for a
 * quota answer — the key is valid and is the user's own. The request is what was refused, so it
 * belongs with the other rejected-request outcome.
 */
fun isGeminiQuotaRefusal(body: String): Boolean {
    if (!isGeminiApiJsonErrorBody(body)) return false
    val lower = body.lowercase()
    return documentedQuotaLimitPhrases.any { lower.contains(it) }
}

/** The quota wording Google itself uses; anything else is not read as a spent limit. */
private val documentedQuotaLimitPhrases = listOf(
    "quota exceeded",
    "quota is exceeded",
    "quota has been exceeded",
    "quota_exceeded",
    "exceeded your current quota",
    "exceeded all quota",
    "out of quota",
    "quota depleted",
    "depleted your quota",
    "quota exhausted",
    "quota has been depleted",
    "quota limit",
    "insufficient quota",
    "resource_exhausted",
)

/**
 * The one wording both the live probe and the chat path use for a refusal that did not arrive from
 * the Gemini API layer. B-42 — it no longer ends at what could not be concluded. The measured case
 * behind that row was Google's edge answering 403 for this IP while the owner's own tunnel was
 * down, and a user handed "the reason cannot be determined" is handed nothing to do; raising the
 * tunnel is what the same measurement showed to work. So the sentence names what was seen and the
 * one action it supports, and still refuses the three conclusions such a body cannot prove: an
 * open route, a refused key, a regional block.
 *
 * The wording is carried as codepoints, sliced off `docs/ISSUES.md` row B-42 rather than retyped,
 * so a test compares codepoints and not a shape on a screen.
 */
fun geminiRefusalOutsideApiLayerFa(code: Int, detail: String): String =
    "\u06a9\u062f $code \u0628\u0627 \u0628\u062f\u0646\u0647\u200c\u0627\u06cc \u06a9\u0647 \u062e\u0637\u0627\u06cc JSON\u0650 \u062e\u0648\u062f\u0650 API \u062c\u0650\u0645\u06cc\u0646\u0627 \u0646\u06cc\u0633\u062a ($detail)\u061b \u0627\u06cc\u0646 \u067e\u0627\u0633\u062e \u0627\u0632 \u0644\u0627\u06cc\u0647\u0654 API \u062c\u0650\u0645\u06cc\u0646\u0627 " +
        "\u0646\u0631\u0633\u06cc\u062f\u0647 \u0627\u0633\u062a\u060c \u0633\u0631\u0648\u0631\u0650 \u06af\u0648\u06af\u0644 \u0627\u06cc\u0646 \u0646\u0634\u0627\u0646\u06cc\u0650 IP \u0631\u0627 \u0646\u0645\u06cc\u200c\u067e\u0630\u06cc\u0631\u062f \u2014 \u06af\u0648\u06af\u0644 \u0627\u06cc\u0646 \u0645\u0633\u06cc\u0631\u0650 \u0627\u06cc\u0646\u062a\u0631\u0646\u062a \u0631\u0627 \u0646\u067e\u0630\u06cc\u0631\u0641\u062a\u061b \u0627\u06af\u0631 \u0641\u06cc\u0644\u062a\u0631\u0634\u06a9\u0646 \u0631\u0648\u0634\u0646 \u0627\u0633\u062a \u062e\u0631\u0648\u062c\u06cc\u0650 \u0622\u0646 \u0631\u0627 \u0639\u0648\u0636 \u06a9\u0646\u060c \u0648\u06af\u0631\u0646\u0647 \u0631\u0648\u0634\u0646\u0634 \u06a9\u0646. \u0627\u062a\u0635\u0627\u0644 \u0628\u0647 \u06af\u0648\u06af\u0644 " +
        "\u0627\u062b\u0628\u0627\u062a \u0646\u0634\u062f\u0647 \u0627\u0633\u062a."

/**
 * A-1 گام ۲ — the raw witnesses printed next to the verdict, so the screen shows what was measured
 * rather than only the bucket the classifier put it in: status code, `Content-Type`, whether the
 * body is JSON at all, and the first 120 characters of it. This is the whole difference between
 * «کلید بد است» and «دیوارِ لبهٔ گوگل است» for anyone holding the phone; the classifier alone could
 * say only that the body was not Gemini's, never what it actually was.
 *
 * Control characters are dropped and the head is capped, so a hostile body cannot spray the screen
 * or an arbitrarily long page get composed. Nothing here echoes the request, so the key never enters
 * the string.
 */
fun probeWitnessFa(code: Int, contentType: String?, body: String): String {
    val trimmed = body.trim()
    val isJson = trimmed.startsWith("{") || trimmed.startsWith("[")
    val head = trimmed.filter { !it.isISOControl() }.take(120)
    return buildString {
        append("شاهد: کد $code")
        append("، content-type=${contentType?.take(60) ?: "فرستاده نشد"}")
        append(if (isJson) "، بدنه JSON است" else "، بدنه JSON نیست")
        if (head.isNotBlank()) append("، ۱۲۰ نویسهٔ اول: ").append(head)
    }
}

/**
 * Every bucket a live probe can land in. Green is reserved for the three `RouteOpen*` verdicts and
 * `ModelsListed` — the only statuses SPEC.md §2.3 names as proof that the packets reached Google.
 * The rest record what was actually measured, so a reviewer can tell 500 from a timeout from a
 * DNS failure instead of seeing all three painted as success. A 403 whose body was not written by
 * the Gemini API layer (`UnattributableRefusal`) is deliberately not green either: such a body
 * supports neither "the key was refused" nor "the region is blocked".
 */
enum class GeminiProbeVerdict {
    ModelsListed,
    RouteOpenMissingArgument,
    RouteOpenUnknownPath,
    RouteOpenKeyRefused,

    /** A 403 whose body is not the documented Gemini JSON error: neither sanction nor key may be claimed. */
    UnattributableRefusal,
    GeoSanctioned,
    ServerRefusal,
    RequestRejected,
    UnexpectedStatus,
    TimedOut,
    ConnectionFailed,
    DnsResolutionFailed,
    TlsFailed,
    TransportError,
}

sealed class GeminiHealthStatus {
    object Idle : GeminiHealthStatus()
    object Checking : GeminiHealthStatus()

    /**
     * B-41 — the key test has no answer to show, and says so about the press that just happened
     * rather than about history. `Idle` means "nothing has ever been tested", which is a claim about
     * the past a refused press knows nothing about, so it cannot be reused as the refusal.
     *
     * The wording travels with the state instead of living in the panels because the same refusal has
     * to read the same way on the AI tab and on the network tab; two per-screen strings is the shape
     * that let `Idle` deny a measurement in two places at once.
     */
    data class NoKeyToTest(
        val message: String =
            "کلیدی ذخیره نبود؛ این لمس چیزی را اندازه‌گیری نکرد و شبکه را نسنجید.",
    ) : GeminiHealthStatus()

    data class Connected(
        val latencyMs: Long,
        val message: String = "ارتباط با سرور گوگل جِمینای برقرار و بدون تحریم است",
        val verdict: GeminiProbeVerdict = GeminiProbeVerdict.ModelsListed,
    ) : GeminiHealthStatus()

    data class SanctionBlocked(
        val httpCode: Int = 403,
        val message: String = "تحریم از سمت گوگل شناسایی شد (HTTP 403). لطفاً دی‌ان‌اس شکن، الکترو یا ۴۰۳ را فعال کنید.",
        val latencyMs: Long? = null,
        val verdict: GeminiProbeVerdict = GeminiProbeVerdict.GeoSanctioned,
    ) : GeminiHealthStatus()

    /** `verdict` is machine readable so the honesty of the wording can be asserted without a screen. */
    data class Error(
        val message: String,
        val latencyMs: Long? = null,
        val verdict: GeminiProbeVerdict = GeminiProbeVerdict.TransportError,
    ) : GeminiHealthStatus()
}

/**
 * B-41 — what the banner says once the key a green verdict was measured with has been deleted. The
 * measurement is not denied — it happened — it simply no longer belongs to anything on the device.
 * Kept here rather than in the panels so the AI tab and the network tab cannot disagree.
 */
fun keyRemovedVerdictVoidedFa(): String =
    "کلید ذخیره‌شده پاک شد؛ نتیجهٔ پروبی که با آن اندازه‌گیری شده بود دیگر مدرک نیست."

/** Short Persian name of a failure bucket; shared so the health card and the assistant never disagree. */
fun probeFailureLabelFa(verdict: GeminiProbeVerdict): String = when (verdict) {
    GeminiProbeVerdict.TimedOut -> "مهلت زمانی پروب به پایان رسید"
    GeminiProbeVerdict.ConnectionFailed -> "سوکت به سرور باز نشد"
    GeminiProbeVerdict.DnsResolutionFailed -> "نام میزبان با دی‌ان‌اس انتخابی resolve نشد"
    GeminiProbeVerdict.TlsFailed -> "دست‌دادن TLS شکست خورد"
    GeminiProbeVerdict.ServerRefusal -> "سرور گوگل خطای سمت خود را پس داد"
    GeminiProbeVerdict.RequestRejected -> "گوگل درخواست را رد کرد"
    GeminiProbeVerdict.UnexpectedStatus -> "پاسخی خارج از هر دستهٔ شناخته‌شده"
    GeminiProbeVerdict.TransportError -> "خطای انتقال شبکه"
    GeminiProbeVerdict.GeoSanctioned -> "گوگل موقعیت جغرافیایی را مسدود کرد"
    GeminiProbeVerdict.ModelsListed -> "فهرست مدل‌ها دریافت شد"
    GeminiProbeVerdict.RouteOpenMissingArgument -> "مسیر باز، آرگومان کلید نبود"
    GeminiProbeVerdict.RouteOpenUnknownPath -> "مسیر باز، هندلِر ناشناخته"
    GeminiProbeVerdict.RouteOpenKeyRefused -> "مسیر باز، کلید رد شد"
    GeminiProbeVerdict.UnattributableRefusal -> "بدنهٔ پاسخ ۴۰۳ از لایهٔ API جِمینا نبود"
}

private fun measuredLatencyFa(latencyMs: Long): String = "تأخیر اندازه‌گیری‌شده ${latencyMs}ms"

/**
 * The one sentence for a request Google itself refused. Lifted out of the `code in 400..499` arm
 * word for word, so a 429 and a 403 quota answer cannot drift into saying two different things about
 * the same refusal. It claims neither an open route nor a refused key — only that the request is not
 * a piece of evidence either way.
 */
private fun geminiRequestRejectedFa(code: Int, measured: String): String =
    "کد $code: گوگل درخواست را رد کرد و این هیچ‌کدام از کدهای مدرکِ مسیر باز نیست ($measured). " +
        "اتصال به گوگل اثبات نشده است."

/**
 * SPEC.md §2.3 and TEST_PLAN.md §3.1 — the whole honesty rule lives in this pure function, so a
 * test can watch 200 / 400 / 404 / 403-geo / 403-key-json / 403-edge-html / 500 land in different
 * buckets with no socket.
 */
fun classifyGeminiProbe(
    code: Int,
    body: String,
    latencyMs: Long,
    contentType: String? = null,
): GeminiHealthStatus {
    val measured = measuredLatencyFa(latencyMs)
    return when {
        code == 200 -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            // This probe is a GET on the model list. On 2026-10-23 the list answered 200 from an
            // Iranian IP while generateContent answered 403 HTML from the same device, so the
            // sentence may not claim "no sanctions" for the calls the app actually makes.
            message = "فهرست مدل‌های جِمینا با کد ۲۰۰ پس داده شد؛ این آزمایش فقط خواندنِ فهرست را " +
                "سنجید، نه تولیدِ محتوا. اسکن و گفتگو باید جدا جواب بدهند ($measured).",
            verdict = GeminiProbeVerdict.ModelsListed,
        )

        code == 400 -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            message = "کد ۴۰۰: درخواست به خودِ سرویس جِمینا رسید ولی آرگومان کلید نداشت؛ تحریم نیست ($measured).",
            verdict = GeminiProbeVerdict.RouteOpenMissingArgument,
        )

        code == 404 -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            message = "کد ۴۰۴: مسیر و دی‌ان‌اس باز است، فقط هندلر پاسخ ناشناخته داد ($measured).",
            verdict = GeminiProbeVerdict.RouteOpenUnknownPath,
        )

        code == 403 && isGeoSanctionResponse(body) -> GeminiHealthStatus.SanctionBlocked(
            httpCode = 403,
            message = "تحریم فعال است (کد ۴۰۳): گوگل در پاسخ موقعیت جغرافیایی شما را نام برده است. " +
                "دی‌ان‌اس شکن، الکترو یا ۴۰۳ را انتخاب کنید ($measured).",
            latencyMs = latencyMs,
        )

        // A spent limit is a refused REQUEST, not a refused KEY: the key quoted in
        // `Quota exceeded for this API key` is the valid one. Asked before the credential arm
        // because such a body names the key and Google's own wording carries PERMISSION_DENIED
        // beside the quota message, so both readings match it.
        code == 403 && isGeminiQuotaRefusal(body) -> GeminiHealthStatus.Error(
            message = geminiRequestRejectedFa(code, measured),
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.RequestRejected,
        )

        // A 403 whose body is the documented Gemini JSON error naming a credential refusal still
        // proves the route; see isGeminiCredentialRefusal for what that body has to look like.
        code == 403 && isGeminiCredentialRefusal(body) -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            message = "کد ۴۰۳ از خودِ API جِمینا و بدون هیچ اشاره‌ای به محدودیت منطقه‌ای: مسیر باز است " +
                "و تنها کلید رد شده است ($measured).",
            verdict = GeminiProbeVerdict.RouteOpenKeyRefused,
        )

        // HTML / empty / garbage under 403: the API layer never answered, so nothing is proven either way.
        // The witness goes in verbatim here — this is the one bucket where the classifier is deliberately
        // unable to conclude, so the screen has to hand over what it did see.
        code == 403 -> GeminiHealthStatus.Error(
            message = geminiRefusalOutsideApiLayerFa(
                code,
                "$measured. ${probeWitnessFa(code, contentType, body)}",
            ),
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.UnattributableRefusal,
        )

        code in 500..599 -> GeminiHealthStatus.Error(
            message = "کد $code از سرور گوگل: خطای سمت سرویس، مدرک باز بودن مسیر نیست ($measured). " +
                "اتصال به گوگل اثبات نشده است.",
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.ServerRefusal,
        )

        code in 400..499 -> GeminiHealthStatus.Error(
            message = geminiRequestRejectedFa(code, measured),
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.RequestRejected,
        )

        else -> GeminiHealthStatus.Error(
            message = "کد غیرمنتظرهٔ $code از سرور دریافت شد ($measured). اتصال به گوگل اثبات نشده است.",
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.UnexpectedStatus,
        )
    }
}

/** Walks the cause chain because OkHttp wraps the real reason one or two levels down. */
fun classifyProbeFailure(error: Throwable): GeminiProbeVerdict {
    var cursor: Throwable? = error
    while (cursor != null) {
        when {
            cursor is UnknownHostException -> return GeminiProbeVerdict.DnsResolutionFailed
            cursor is SSLException -> return GeminiProbeVerdict.TlsFailed
            cursor is SocketTimeoutException -> return GeminiProbeVerdict.TimedOut
            cursor is ConnectException -> return GeminiProbeVerdict.ConnectionFailed
        }
        val message = cursor.message?.lowercase()
        if (message != null) {
            // B-78 — the third witness is this app's own resolver headline, referenced as
            // AntiSanctionDns.DNS_FAILURE_HEADLINE_FA and never copied: dnsFailureMessage() wraps it in a
            // plain IOException that production throws, and the English device phrases alone did not see
            // it. Left out, the health card called that exception a generic transport error while the
            // vision path already called the very same exception resolver silence — two verdicts for one
            // exception, and the generic one is what decides the "change your route" action. `.lowercase()`
            // above is identity on Persian, so the needle still matches the lowered message.
            if (message.contains("unable to resolve host") ||
                message.contains("failed to resolve") ||
                message.contains(AntiSanctionDns.DNS_FAILURE_HEADLINE_FA)
            ) {
                return GeminiProbeVerdict.DnsResolutionFailed
            }
            if (message.contains("timed out") || message.contains("timeout")) {
                return GeminiProbeVerdict.TimedOut
            }
        }
        cursor = cursor.cause
    }
    return GeminiProbeVerdict.TransportError
}

/** The probe never produced an HTTP status, so nothing about the route may be claimed as proven. */
fun classifyGeminiProbeFailure(error: Throwable, latencyMs: Long): GeminiHealthStatus {
    val verdict = classifyProbeFailure(error)
    val detail = (error.localizedMessage ?: error.message)?.takeIf { it.isNotBlank() }
    return GeminiHealthStatus.Error(
        message = probeFailureLabelFa(verdict) +
            (if (detail == null) "" else " (${detail.take(160)})") +
            " — " + measuredLatencyFa(latencyMs) + "، اتصال به گوگل اثبات نشده است.",
        latencyMs = latencyMs,
        verdict = verdict,
    )
}

data class DnsLatencyResult(
    val mode: DnsMode,
    val latencyMs: Long,
    val isSuccess: Boolean,
    val resolvedIp: String? = null
)

class AppNetworkManager(
    private var dnsConfig: DnsConfig = DnsConfig(),
    /**
     * The resolver this client and [testDnsLatency] both ask, injectable so a test can prove the
     * measurement takes the same two hops `AntiSanctionDns.lookup` takes without opening a socket. The
     * default is the class's own resolver built from [dnsConfig], so every existing call site that
     * writes `AppNetworkManager()` is unaffected. [updateConfig] still configures the instance that is
     * in use, injected or not.
     */
    val antiSanctionDns: AntiSanctionDns = AntiSanctionDns(dnsConfig),
) {

    private var okHttpClient: OkHttpClient = buildClient()

    fun getClient(): OkHttpClient = okHttpClient

    fun updateConfig(newConfig: DnsConfig) {
        this.dnsConfig = newConfig
        antiSanctionDns.updateConfig(newConfig)
        this.okHttpClient = buildClient()
    }

    fun getCurrentConfig(): DnsConfig = dnsConfig

    private fun buildClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .dns(antiSanctionDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)

        if (dnsConfig.proxyEnabled && dnsConfig.proxyHost.isNotBlank()) {
            val type = when (dnsConfig.proxyType) {
                ProxyType.HTTP -> Proxy.Type.HTTP
                ProxyType.SOCKS5 -> Proxy.Type.SOCKS
            }
            val proxy = Proxy(type, InetSocketAddress(dnsConfig.proxyHost, dnsConfig.proxyPort))
            builder.proxy(proxy)

            // OkHttp only performs proxy authentication for HTTP proxies. A SOCKS5 tunnel has
            // no place to put credentials, so the client-side authenticator is deliberately
            // left unset rather than pretending the handshake succeeded.
            if (dnsConfig.hasProxyCredentials && dnsConfig.proxyType == ProxyType.HTTP) {
                builder.proxyAuthenticator { _, response ->
                    val credential = Credentials.basic(dnsConfig.proxyUser, dnsConfig.proxyPass)
                    response.request.newBuilder().header("Proxy-Authorization", credential).build()
                }
            }
        }

        return builder.build()
    }

    /** True when the saved proxy needs credentials that this client cannot present. */
    fun proxyCredentialsUnsupported(): Boolean =
        dnsConfig.hasProxyCredentials && dnsConfig.proxyType == ProxyType.SOCKS5

    suspend fun testDnsLatency(mode: DnsMode): DnsLatencyResult = withContext(Dispatchers.IO) {
        val testHostname = "generativelanguage.googleapis.com"
        val start = System.currentTimeMillis()

        if (mode == DnsMode.SYSTEM) {
            return@withContext try {
                val addresses = okhttp3.Dns.SYSTEM.lookup(testHostname)
                val duration = System.currentTimeMillis() - start
                DnsLatencyResult(mode, duration, true, addresses.firstOrNull()?.hostAddress)
            } catch (e: Exception) {
                val duration = System.currentTimeMillis() - start
                DnsLatencyResult(mode, duration, false, null)
            }
        }

        val ips = when (mode) {
            DnsMode.CUSTOM -> listOfNotNull(
                dnsConfig.customPrimaryIp.takeIf { it.isNotBlank() },
                dnsConfig.customSecondaryIp.takeIf { it.isNotBlank() }
            )
            else -> listOfNotNull(mode.primaryIp, mode.secondaryIp)
        }

        if (ips.isEmpty()) {
            return@withContext DnsLatencyResult(mode, 0, false, null)
        }

        for (ip in ips) {
            // The same two hops AntiSanctionDns.lookup makes, in the same order: UDP first, then TCP
            // on the SAME server. Measuring UDP alone called a working resolver failed on exactly the
            // carrier network this resolver is written for — a firewall that drops UDP 53 while letting
            // TCP 53 through — so the settings screen and the app disagreed about the same network.
            // `lookup` itself is untouched; this screen now asks it the same two questions.
            val viaUdp = try {
                antiSanctionDns.queryUdpDns(testHostname, ip, timeoutMs = 2500)
            } catch (_: Exception) {
                emptyList<InetAddress>()
            }
            val addresses = viaUdp.ifEmpty {
                try {
                    antiSanctionDns.queryTcpDns(testHostname, ip, timeoutMs = 2500)
                } catch (_: Exception) {
                    emptyList<InetAddress>()
                }
            }
            if (addresses.isNotEmpty()) {
                val duration = System.currentTimeMillis() - start
                return@withContext DnsLatencyResult(mode, duration, true, addresses.first().hostAddress)
            }
        }

        val duration = System.currentTimeMillis() - start
        DnsLatencyResult(mode, duration, false, null)
    }

    suspend fun checkGeminiConnectivity(apiKey: String = ""): GeminiHealthStatus = withContext(Dispatchers.IO) {
        // SPEC.md §5.3 — always probe the documented model list endpoint. Without a key Google
        // answers 403 "API key not valid", which proves the route is open; only a body naming a
        // location/geography restriction is a sanction. The key rides in a header, never in the URL.
        val request = Request.Builder()
            .url(GEMINI_PROBE_ENDPOINT)
            .header("User-Agent", "RialKhan-Android/1.0")
            .apply { if (apiKey.isNotBlank()) header(GEMINI_API_KEY_HEADER, apiKey) }
            .build()

        val start = System.currentTimeMillis()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: Exception) {
                    // The status is still a real measurement even when the body cannot be read;
                    // classifyGeminiProbe then lands in `UnattributableRefusal` rather than inventing
                    // either a sanction or a refused key out of a body it never saw.
                    ""
                }
                classifyGeminiProbe(
                    code = response.code,
                    body = body,
                    latencyMs = latency,
                    contentType = response.header("Content-Type"),
                )
            }
        } catch (e: Exception) {
            classifyGeminiProbeFailure(e, System.currentTimeMillis() - start)
        }
    }
}
