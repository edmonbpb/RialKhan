package com.rialkhan.app.util

import android.content.Context
import androidx.compose.runtime.Immutable
import com.rialkhan.app.data.network.DnsConfig
import com.rialkhan.app.data.network.DnsMode
import com.rialkhan.app.data.network.ProxyType
import com.rialkhan.app.ui.theme.AppFontColorPreference
import com.rialkhan.app.ui.theme.AppFontFamily
import com.rialkhan.app.ui.theme.AppFontSize
import com.rialkhan.app.ui.theme.AppTypographyConfig
import com.rialkhan.app.ui.theme.AppThemeMode
import com.rialkhan.app.ui.theme.DayNightMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SPEC.md §1 — persisted user preferences.
 *
 * Before this existed the theme, skin, DNS selection and API key lived only in a ViewModel,
 * so every launch silently reset them (and dropped the Gemini key the user paid for).
 */
@Immutable
data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.GLASSMORPHISM,
    val dayNight: DayNightMode = DayNightMode.AUTO,
    val font: AppTypographyConfig = AppTypographyConfig(),
    val dnsMode: DnsMode = DnsMode.SHECAN,
    val customDnsPrimary: String = "",
    val customDnsSecondary: String = "",
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyUser: String = "",
    val proxyPass: String = "",
    val voiceRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
) {
    val dnsConfig: DnsConfig
        get() = DnsConfig(
            mode = dnsMode,
            customPrimaryIp = customDnsPrimary,
            customSecondaryIp = customDnsSecondary,
            proxyEnabled = proxyEnabled,
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            proxyType = proxyType,
            proxyUser = proxyUser,
            proxyPass = proxyPass,
        )
}

class ThemePreferencesManager(context: Context) {

    private val store = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(read())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    fun current(): AppPreferences = _preferences.value

    fun update(transform: (AppPreferences) -> AppPreferences) {
        val next = transform(_preferences.value)
        _preferences.value = next
        write(next)
    }

    private fun read(): AppPreferences = AppPreferences(
        themeMode = enumOrDefault(KEY_THEME, AppThemeMode.GLASSMORPHISM),
        dayNight = enumOrDefault(KEY_DAY_NIGHT, DayNightMode.AUTO),
        font = AppTypographyConfig(
            family = enumOrDefault(KEY_FONT_FAMILY, AppFontFamily.VAZIRMATN),
            size = enumOrDefault(KEY_FONT_SIZE, AppFontSize.STANDARD),
            colorPreference = enumOrDefault(KEY_FONT_COLOR, AppFontColorPreference.THEME_DEFAULT),
        ),
        dnsMode = enumOrDefault(KEY_DNS_MODE, DnsMode.SHECAN),
        customDnsPrimary = store.getString(KEY_DNS_CUSTOM_1, "").orEmpty(),
        customDnsSecondary = store.getString(KEY_DNS_CUSTOM_2, "").orEmpty(),
        proxyEnabled = store.getBoolean(KEY_PROXY_ENABLED, false),
        proxyHost = store.getString(KEY_PROXY_HOST, "127.0.0.1").orEmpty(),
        proxyPort = store.getInt(KEY_PROXY_PORT, 10808),
        proxyType = enumOrDefault(KEY_PROXY_TYPE, ProxyType.SOCKS5),
        proxyUser = store.getString(KEY_PROXY_USER, "").orEmpty(),
        proxyPass = store.getString(KEY_PROXY_PASS, "").orEmpty(),
        voiceRate = store.getFloat(KEY_VOICE_RATE, 1.0f),
        voicePitch = store.getFloat(KEY_VOICE_PITCH, 1.0f),
    )

    private fun write(prefs: AppPreferences) {
        store.edit()
            .putString(KEY_THEME, prefs.themeMode.name)
            .putString(KEY_DAY_NIGHT, prefs.dayNight.name)
            .putString(KEY_FONT_FAMILY, prefs.font.family.name)
            .putString(KEY_FONT_SIZE, prefs.font.size.name)
            .putString(KEY_FONT_COLOR, prefs.font.colorPreference.name)
            .putString(KEY_DNS_MODE, prefs.dnsMode.name)
            .putString(KEY_DNS_CUSTOM_1, prefs.customDnsPrimary)
            .putString(KEY_DNS_CUSTOM_2, prefs.customDnsSecondary)
            .putBoolean(KEY_PROXY_ENABLED, prefs.proxyEnabled)
            .putString(KEY_PROXY_HOST, prefs.proxyHost)
            .putInt(KEY_PROXY_PORT, prefs.proxyPort)
            .putString(KEY_PROXY_TYPE, prefs.proxyType.name)
            .putString(KEY_PROXY_USER, prefs.proxyUser)
            .putString(KEY_PROXY_PASS, prefs.proxyPass)
            .putFloat(KEY_VOICE_RATE, prefs.voiceRate)
            .putFloat(KEY_VOICE_PITCH, prefs.voicePitch)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(key: String, default: T): T {
        val raw = store.getString(key, null) ?: return default
        return enumValueOrNull<T>(raw) ?: default
    }

    companion object {
        private const val PREFS_NAME = "rialkhan_preferences"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_DAY_NIGHT = "day_night_mode"
        private const val KEY_FONT_FAMILY = "font_family"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_FONT_COLOR = "font_color"
        private const val KEY_DNS_MODE = "dns_mode"
        private const val KEY_DNS_CUSTOM_1 = "dns_custom_1"
        private const val KEY_DNS_CUSTOM_2 = "dns_custom_2"
        private const val KEY_PROXY_ENABLED = "proxy_enabled"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_PROXY_TYPE = "proxy_type"
        private const val KEY_PROXY_USER = "proxy_user"
        private const val KEY_PROXY_PASS = "proxy_pass"
        private const val KEY_VOICE_RATE = "voice_rate"
        private const val KEY_VOICE_PITCH = "voice_pitch"
    }
}

private inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? =
    T::class.java.enumConstants?.firstOrNull { it.name == name }
