package com.rialkhan.app.data.network

/**
 * Wave 3 — the anti-sanction DNS resolvers were deleted from the app on the owner's instruction of
 * 2026-11-05 («روشهای ضد تحریم دی‌ان‌اس را به کل از برنامه حذف کن چون کار نمیکنند»), and this file
 * replaces the old `DnsConfig`. What is left is only the proxy half: name resolution now belongs to
 * the operating system, which is what a working tunnel already provides.
 */
enum class ProxyType(val titleFa: String, val defaultPort: Int) {
    HTTP("پروکسی HTTP", 8080),
    SOCKS5("پروکسی SOCKS5", 10808),
}

data class NetworkConfig(
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyUser: String = "",
    val proxyPass: String = "",
) {
    val hasProxyCredentials: Boolean
        get() = proxyEnabled && proxyUser.isNotBlank() && proxyPass.isNotBlank()
}
