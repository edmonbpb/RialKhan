package com.rialkhan.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** The documented Gemini model-list endpoint used for the live sanction probe. */
const val GEMINI_PROBE_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"

/**
 * TEST_PLAN.md §3.1 — decides whether an HTTP 403 body is a geographic sanction.
 *
 * `PERMISSION_DENIED` on its own is ambiguous: Google returns it for an invalid key too, and
 * reporting that as a sanction would show a red box on a working connection. A sanction needs a
 * place word, so a bare key error keeps reporting "route open".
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
    return lower.contains("permission_denied") &&
        listOf("location", "country", "region", "geograph").any { lower.contains(it) }
}

sealed class GeminiHealthStatus {
    object Idle : GeminiHealthStatus()
    object Checking : GeminiHealthStatus()
    data class Connected(val latencyMs: Long, val message: String = "ارتباط با سرور گوگل جِمینای برقرار و بدون تحریم است") : GeminiHealthStatus()
    data class SanctionBlocked(val httpCode: Int = 403, val message: String = "تحریم از سمت گوگل شناسایی شد (HTTP 403). لطفاً دی‌ان‌اس شکن، الکترو یا ۴۰۳ را فعال کنید.") : GeminiHealthStatus()
    data class Error(val message: String) : GeminiHealthStatus()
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
        // location/geography restriction is a sanction.
        val url = if (apiKey.isNotBlank()) {
            "$GEMINI_PROBE_ENDPOINT?key=$apiKey"
        } else {
            GEMINI_PROBE_ENDPOINT
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "RialKhan-Android/1.0")
            .build()

        val start = System.currentTimeMillis()
        try {
            val response = okHttpClient.newCall(request).execute()
            val latency = System.currentTimeMillis() - start
            val code = response.code

            when {
                code == 403 -> {
                    val body = response.body?.string() ?: ""
                    if (isGeoSanctionResponse(body)) {
                        GeminiHealthStatus.SanctionBlocked(
                            httpCode = 403,
                            message = "تحریم فعال است (کد ۴۰۳): سرور گوگل موقعیت آی‌پی شما را مسدود کرده است. " +
                                "دی‌ان‌اس شکن، الکترو یا ۴۰۳ را انتخاب کنید.",
                        )
                    } else {
                        // A 403 that names the API key, not the region, means the route is open.
                        GeminiHealthStatus.Connected(
                            latencyMs = latency,
                            message = "مسیر ارتباط باز است (کد $code بدون مسدودسازی منطقه‌ای).",
                        )
                    }
                }
                code == 400 || code == 200 -> {
                    // 200 = Success, 400 = Missing or invalid API key but reached Gemini successfully!
                    GeminiHealthStatus.Connected(latencyMs = latency)
                }
                code == 404 -> {
                    GeminiHealthStatus.Connected(latencyMs = latency, message = "اتصال بدون تحریم به گوگل تأیید شد.")
                }
                else -> {
                    GeminiHealthStatus.Connected(latencyMs = latency, message = "پاسخ از سرور دریافت شد (کد $code)")
                }
            }
        } catch (e: Exception) {
            GeminiHealthStatus.Error("خطا در برقراری ارتباط با گوگل: ${e.localizedMessage ?: e.message}")
        }
    }
}
