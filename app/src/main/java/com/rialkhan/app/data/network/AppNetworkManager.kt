package com.rialkhan.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import java.net.ConnectException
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
 * Every bucket a live probe can land in. Green is reserved for the three `RouteOpen*` verdicts and
 * `ModelsListed` — the only statuses SPEC.md §2.3 names as proof that the packets reached Google.
 * The rest record what was actually measured, so a reviewer can tell 500 from a timeout from a
 * DNS failure instead of seeing all three painted as success.
 */
enum class GeminiProbeVerdict {
    ModelsListed,
    RouteOpenMissingArgument,
    RouteOpenUnknownPath,
    RouteOpenKeyRefused,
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
}

private fun measuredLatencyFa(latencyMs: Long): String = "تأخیر اندازه‌گیری‌شده ${latencyMs}ms"

/**
 * SPEC.md §2.3 and TEST_PLAN.md §3.1 — the whole honesty rule lives in this pure function, so a
 * test can watch 200 / 400 / 404 / 403-geo / 403-key / 500 land in different buckets with no socket.
 */
fun classifyGeminiProbe(code: Int, body: String, latencyMs: Long): GeminiHealthStatus {
    val measured = measuredLatencyFa(latencyMs)
    return when {
        code == 200 -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            message = "فهرست مدل‌های جِمینا با کد ۲۰۰ پس داده شد؛ مسیر باز و بدون تحریم است ($measured).",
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

        // A 403 that names the key and no place at all still proves the route; see isGeoSanctionResponse.
        code == 403 -> GeminiHealthStatus.Connected(
            latencyMs = latencyMs,
            message = "کد ۴۰۳ بدون هیچ اشاره‌ای به محدودیت منطقه‌ای: مسیر باز است و تنها کلید رد شده است ($measured).",
            verdict = GeminiProbeVerdict.RouteOpenKeyRefused,
        )

        code in 500..599 -> GeminiHealthStatus.Error(
            message = "کد $code از سرور گوگل: خطای سمت سرویس، مدرک باز بودن مسیر نیست ($measured). " +
                "اتصال به گوگل اثبات نشده است.",
            latencyMs = latencyMs,
            verdict = GeminiProbeVerdict.ServerRefusal,
        )

        code in 400..499 -> GeminiHealthStatus.Error(
            message = "کد $code: گوگل درخواست را رد کرد و این هیچ‌کدام از کدهای مدرکِ مسیر باز نیست ($measured). " +
                "اتصال به گوگل اثبات نشده است.",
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
            if (message.contains("unable to resolve host") || message.contains("failed to resolve")) {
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
    private var dnsConfig: DnsConfig = DnsConfig()
) {
    val antiSanctionDns = AntiSanctionDns(dnsConfig)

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
            try {
                val addresses = antiSanctionDns.queryUdpDns(testHostname, ip, timeoutMs = 2500)
                if (addresses.isNotEmpty()) {
                    val duration = System.currentTimeMillis() - start
                    return@withContext DnsLatencyResult(mode, duration, true, addresses.first().hostAddress)
                }
            } catch (_: Exception) {
            }
        }

        val duration = System.currentTimeMillis() - start
        DnsLatencyResult(mode, duration, false, null)
    }

    suspend fun checkGeminiConnectivity(apiKey: String = ""): GeminiHealthStatus = withContext(Dispatchers.IO) {
        // SPEC.md §2.3 — always probe the documented model list endpoint. Without a key Google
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
                    // classifyGeminiProbe then reports the 403 as "no location named", not as a sanction.
                    ""
                }
                classifyGeminiProbe(code = response.code, body = body, latencyMs = latency)
            }
        } catch (e: Exception) {
            classifyGeminiProbeFailure(e, System.currentTimeMillis() - start)
        }
    }
}
