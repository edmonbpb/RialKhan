package com.rialkhan.app.data.network

enum class DnsMode(
    val titleFa: String,
    val descriptionFa: String,
    val primaryIp: String?,
    val secondaryIp: String?
) {
    SYSTEM(
        titleFa = "پیش‌فرض سیستم",
        descriptionFa = "استفاده از DNS پیش‌فرض سیستم‌عامل / شبکه وای‌فای یا همراه",
        primaryIp = null,
        secondaryIp = null
    ),
    SHECAN(
        titleFa = "شکن (Shecan)",
        descriptionFa = "سرویس تحریم‌شکن شکن جهت دسترسی به سرویس‌های گوگل و هوش مصنوعی",
        primaryIp = "178.22.122.100",
        secondaryIp = "185.51.200.2"
    ),
    ELECTRO(
        titleFa = "الکترو (Electro)",
        descriptionFa = "سرویس تحریم‌شکن الکترو با پایداری بالا در شبکه‌های داخلی",
        primaryIp = "78.157.42.100",
        secondaryIp = "78.157.42.101"
    ),
    DNS_403(
        titleFa = "سامانه ۴۰۳ (403.online)",
        descriptionFa = "سرویس دورزدن تحریم‌های فناوری و برنامه‌نویسی",
        primaryIp = "10.202.10.202",
        secondaryIp = "10.202.10.102"
    ),
    RADAR(
        titleFa = "رادار بازی (Radar)",
        descriptionFa = "دی‌ان‌اس با پینگ کم و دسترسی سریع به کلاودفلر و گوگل",
        primaryIp = "10.202.10.10",
        secondaryIp = "10.202.10.11"
    ),
    HOST_IRAN(
        titleFa = "هاست‌ایران (HostIran)",
        descriptionFa = "دی‌ان‌اس داخلی با دسترسی پایدار به سرویس‌های ابری و هوش مصنوعی",
        primaryIp = "172.104.2.10",
        secondaryIp = "172.104.96.10"
    ),
    BOGHR(
        titleFa = "بگذر (Boghr)",
        descriptionFa = "سرویس دورزنندهٔ تحریم با پوشش دامنه‌های گوگل",
        primaryIp = "185.55.226.66",
        secondaryIp = "185.55.225.66"
    ),
    CLOUDFLARE(
        titleFa = "کلادفلر (1.1.1.1)",
        descriptionFa = "ری‌زالو عمومی و سریع؛ تحریم را دور نمی‌زند اما تشخیص خطا را آسان می‌کند",
        primaryIp = "1.1.1.1",
        secondaryIp = "1.0.0.2"
    ),
    GOOGLE_DNS(
        titleFa = "گوگل (8.8.8.8)",
        descriptionFa = "دی‌ان‌اس عمومی گوگل برای مقایسه و سنجش خط پایه",
        primaryIp = "8.8.8.8",
        secondaryIp = "8.8.4.4"
    ),
    CUSTOM(
        titleFa = "دی‌ان‌اس سفارشی",
        descriptionFa = "تعیین آدرس IP دی‌ان‌اس سرور دلخواه کاربر",
        primaryIp = null,
        secondaryIp = null
    )
}

data class DnsConfig(
    val mode: DnsMode = DnsMode.SHECAN,
    val customPrimaryIp: String = "",
    val customSecondaryIp: String = "",
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyUser: String = "",
    val proxyPass: String = ""
) {
    /** Only a custom selection can supply user IPs; every anti-sanction mode has fixed servers. */
    fun getEffectiveIps(): List<String> = when (mode) {
        DnsMode.SYSTEM -> emptyList()
        DnsMode.CUSTOM -> listOf(
            customPrimaryIp.trim(),
            customSecondaryIp.trim(),
        ).filter { it.isNotBlank() }

        else -> listOfNotNull(mode.primaryIp, mode.secondaryIp)
    }

    /** True when the socket must authenticate to the proxy (TASKS.md §3.1). */
    val hasProxyCredentials: Boolean
        get() = proxyEnabled && proxyUser.isNotBlank() && proxyPass.isNotBlank()
}

enum class ProxyType(
    val titleFa: String,
    val defaultPort: Int,
) {
    HTTP("پروکسی HTTP", 8080),
    SOCKS5("پروکسی SOCKS5", 10808),
}
