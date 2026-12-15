package com.rialkhan.app.util

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import com.rialkhan.app.data.network.NetworkConfig
import com.rialkhan.app.data.network.ProxyType
import com.rialkhan.app.domain.offline.ScanEnginePreference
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
 * Before this existed the theme, skin, proxy settings and API key lived only in a ViewModel,
 * so every launch silently reset them (and dropped the Gemini key the user paid for).
 */
@Immutable
data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.GLASSMORPHISM,
    val dayNight: DayNightMode = DayNightMode.AUTO,
    val font: AppTypographyConfig = AppTypographyConfig(),
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyUser: String = "",
    val proxyPass: String = "",
    val voiceRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    /**
     * B-53 — the tick the register row asks for. Off by default and never turned on by the app:
     * an automatic push that starts spending the owner's Drive quota on its own is the
     * silent-billing path this register keeps closing, so the only way in is the user's own press.
     */
    val autoDriveBackupEnabled: Boolean = false,
    val appLockEnabled: Boolean = false,
    /**
     * One-time security nudge: true once the suggestion dialog has been shown (or dismissed) so it
     * never returns. Off by default, and only ever set to true — see
     * [com.rialkhan.app.ui.viewmodel.MainViewModel.markAppLockSuggestionShown].
     */
    val appLockSuggestionShown: Boolean = false,
    /** Which [LockChoice] the user picked; stored as the enum name, an unknown value reads as AnyAvailable. */
    val appLockMethod: String = LockChoice.AnyAvailable.name,
    /** شناسهٔ مدل آفلاین فعال؛ رشتهٔ خالی یعنی هیچ مدلی فعال نیست. */
    val activeOfflineModelId: String = "",
    /** موتور انتخابی کاربر برای اسکن و گفت‌وگو؛ نام [ScanEnginePreference] ذخیره می‌شود. */
    val scanEnginePreference: String = ScanEnginePreference.Auto.name,
) {
    val networkConfig: NetworkConfig
        get() = NetworkConfig(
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

    /**
     * Shared-prefs sync: a download finishing in the WorkManager worker builds its own manager, so
     * this listener republishes the persisted state into this instance's stream.
     */
    private val preferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _preferences.value = read() }

    init {
        store.registerOnSharedPreferenceChangeListener(preferenceChangeListener)
    }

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
        proxyEnabled = store.getBoolean(KEY_PROXY_ENABLED, false),
        proxyHost = store.getString(KEY_PROXY_HOST, "127.0.0.1").orEmpty(),
        proxyPort = store.getInt(KEY_PROXY_PORT, 10808),
        proxyType = enumOrDefault(KEY_PROXY_TYPE, ProxyType.SOCKS5),
        proxyUser = store.getString(KEY_PROXY_USER, "").orEmpty(),
        proxyPass = store.getString(KEY_PROXY_PASS, "").orEmpty(),
        voiceRate = store.getFloat(KEY_VOICE_RATE, 1.0f),
        voicePitch = store.getFloat(KEY_VOICE_PITCH, 1.0f),
        autoDriveBackupEnabled = store.getBoolean(KEY_AUTO_DRIVE_BACKUP, false),
        appLockEnabled = store.getBoolean(KEY_APP_LOCK_ENABLED, false),
        appLockSuggestionShown = store.getBoolean(KEY_APP_LOCK_SUGGESTION, false),
        appLockMethod = store.getString(KEY_APP_LOCK_METHOD, LockChoice.AnyAvailable.name).orEmpty(),
        activeOfflineModelId = store.getString(KEY_ACTIVE_OFFLINE_MODEL_ID, "").orEmpty(),
        scanEnginePreference = enumOrDefault(KEY_SCAN_ENGINE, ScanEnginePreference.Auto).name,
    )

    private fun write(prefs: AppPreferences) {
        store.edit()
            .putString(KEY_THEME, prefs.themeMode.name)
            .putString(KEY_DAY_NIGHT, prefs.dayNight.name)
            .putString(KEY_FONT_FAMILY, prefs.font.family.name)
            .putString(KEY_FONT_SIZE, prefs.font.size.name)
            .putString(KEY_FONT_COLOR, prefs.font.colorPreference.name)
            .putBoolean(KEY_PROXY_ENABLED, prefs.proxyEnabled)
            .putString(KEY_PROXY_HOST, prefs.proxyHost)
            .putInt(KEY_PROXY_PORT, prefs.proxyPort)
            .putString(KEY_PROXY_TYPE, prefs.proxyType.name)
            .putString(KEY_PROXY_USER, prefs.proxyUser)
            .putString(KEY_PROXY_PASS, prefs.proxyPass)
            .putFloat(KEY_VOICE_RATE, prefs.voiceRate)
            .putFloat(KEY_VOICE_PITCH, prefs.voicePitch)
            .putBoolean(KEY_AUTO_DRIVE_BACKUP, prefs.autoDriveBackupEnabled)
            .putBoolean(KEY_APP_LOCK_ENABLED, prefs.appLockEnabled)
            .putBoolean(KEY_APP_LOCK_SUGGESTION, prefs.appLockSuggestionShown)
            .putString(KEY_APP_LOCK_METHOD, prefs.appLockMethod)
            .putString(KEY_ACTIVE_OFFLINE_MODEL_ID, prefs.activeOfflineModelId)
            .putString(KEY_SCAN_ENGINE, prefs.scanEnginePreference)
            .apply()
    }

    /**
     * B-53 — the last fingerprint this device saw *backed up*, and the instant the cloud copy was
     * written. Both are machine state rather than a user setting, so they are read and written
     * directly instead of riding along in [AppPreferences], which [update] rewrites whole.
     *
     * Persisting them is the point: a baseline held only in memory would read "never backed up" on
     * every app start, and the first tick of every session would push the whole document and every
     * picture on it. That is a full upload per launch, paid for by a user who pressed nothing.
     */
    fun autoBackupBaseline(): String = store.getString(KEY_AUTO_BACKUP_BASELINE, "").orEmpty()

    fun setAutoBackupBaseline(fingerprint: String) {
        store.edit().putString(KEY_AUTO_BACKUP_BASELINE, fingerprint).apply()
    }

    /** When this device last put its own copy into the account, as [System.currentTimeMillis]. */
    fun lastCloudBackupAtEpochMs(): Long = store.getLong(KEY_CLOUD_BACKUP_AT, 0L)

    fun setLastCloudBackupAtEpochMs(epochMs: Long) {
        store.edit().putLong(KEY_CLOUD_BACKUP_AT, epochMs).apply()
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
        private const val KEY_PROXY_ENABLED = "proxy_enabled"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_PROXY_TYPE = "proxy_type"
        private const val KEY_PROXY_USER = "proxy_user"
        private const val KEY_PROXY_PASS = "proxy_pass"
        private const val KEY_VOICE_RATE = "voice_rate"
        private const val KEY_VOICE_PITCH = "voice_pitch"

        /** B-53 — the three names the automatic Drive backup lives under. */
        private const val KEY_AUTO_DRIVE_BACKUP = "auto_drive_backup_enabled"
        private const val KEY_AUTO_BACKUP_BASELINE = "auto_backup_fingerprint"
        private const val KEY_CLOUD_BACKUP_AT = "cloud_backup_at_epoch_ms"

        const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

        /** One-time security nudge; true once the suggestion was shown or dismissed. */
        const val KEY_APP_LOCK_SUGGESTION = "app_lock_suggestion_shown"

        /** Which lock the user picked, stored as the [LockChoice] enum name. */
        const val KEY_APP_LOCK_METHOD = "app_lock_method"

        /** شناسهٔ مدل آفلاین فعال برای اجرای Gemma. */
        const val KEY_ACTIVE_OFFLINE_MODEL_ID = "active_offline_model_id"

        /** موتور انتخابی کاربر برای اسکن و گفت‌وگو؛ نام [ScanEnginePreference] ذخیره می‌شود. */
        const val KEY_SCAN_ENGINE = "scan_engine_preference"
    }
}

private inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? =
    T::class.java.enumConstants?.firstOrNull { it.name == name }
