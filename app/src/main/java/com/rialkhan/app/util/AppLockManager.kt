package com.rialkhan.app.util

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The three authenticators the «امنیت» tab reports on, one row each. */
enum class AuthMethod { StrongBiometric, WeakBiometric, DeviceCredential }

/**
 * The one mapping [AppLockManager.methodsAvailable] is: each method and the code its own
 * `canAuthenticate` answered with. Pure and Android-free (the three codes are plain ints) so a JVM
 * test can pin what each answer becomes without an Android runtime; `BIOMETRIC_SUCCESS` in a slot
 * means that method is available and enrolled.
 */
internal fun authMethodStatusFor(
    strongCode: Int,
    weakCode: Int,
    credentialCode: Int,
): Map<AuthMethod, Int> = mapOf(
    AuthMethod.StrongBiometric to strongCode,
    AuthMethod.WeakBiometric to weakCode,
    AuthMethod.DeviceCredential to credentialCode,
)

/**
 * Biometric & Device Credential App Lock Manager.
 *
 * Enforces application-level locking using biometric authentication (fingerprint / face)
 * or device credentials (PIN / Pattern / Password).
 *
 * Invariant: Never configure a negative button when [BiometricManager.Authenticators.DEVICE_CREDENTIAL]
 * is allowed, as Android throws [IllegalArgumentException].
 */
class AppLockManager {

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    fun unlock() {
        _isUnlocked.value = true
    }

    fun lock() {
        _isUnlocked.value = false
    }

    fun isLocked(appLockEnabled: Boolean): Boolean = appLockEnabled && !_isUnlocked.value

    fun canAuthenticate(context: Context): Int =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)

    fun isAuthenticationAvailable(context: Context): Boolean =
        canAuthenticate(context) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Each method's own answer, asked separately so a device with a PIN but no fingerprint reports
     * exactly that. The code is a `BiometricManager.BIOMETRIC_*` constant; `BIOMETRIC_SUCCESS` means
     * that method is available and enrolled.
     */
    fun methodsAvailable(context: Context): Map<AuthMethod, Int> {
        val manager = BiometricManager.from(context)
        return authMethodStatusFor(
            strongCode = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG),
            weakCode = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK),
            credentialCode = manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL),
        )
    }

    fun buildPromptInfo(
        title: String = DEFAULT_TITLE,
        subtitle: String = DEFAULT_SUBTITLE,
    ): BiometricPrompt.PromptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(AUTHENTICATORS)
        .build()

    companion object {
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        const val DEFAULT_TITLE = "قفل برنامه"
        const val DEFAULT_SUBTITLE = "تأیید هویت با اثر انگشت یا رمز گوشی برای ورود"
        const val LOCK_SCREEN_PROMPT = "ریال‌خوان قفل است"
        const val UNLOCK_BUTTON_TEXT = "باز کردن با اثر انگشت یا رمز"

        private val defaultInstance = AppLockManager()

        val isUnlocked: StateFlow<Boolean> get() = defaultInstance.isUnlocked

        fun unlock() = defaultInstance.unlock()
        fun lock() = defaultInstance.lock()
        fun isLocked(appLockEnabled: Boolean): Boolean = defaultInstance.isLocked(appLockEnabled)

        fun canAuthenticate(context: Context): Int = defaultInstance.canAuthenticate(context)
        fun isAuthenticationAvailable(context: Context): Boolean = defaultInstance.isAuthenticationAvailable(context)
        fun methodsAvailable(context: Context): Map<AuthMethod, Int> = defaultInstance.methodsAvailable(context)

        fun buildPromptInfo(
            title: String = DEFAULT_TITLE,
            subtitle: String = DEFAULT_SUBTITLE,
        ): BiometricPrompt.PromptInfo = defaultInstance.buildPromptInfo(title, subtitle)
    }
}
