package com.rialkhan.app.util

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The three authenticators the «امنیت» tab reports on, one row each. */
enum class AuthMethod { StrongBiometric, WeakBiometric, DeviceCredential }

/** Which lock the user chose to protect the app with; the stored form is the enum name. */
enum class LockChoice { AnyAvailable, StrongBiometric, WeakBiometric, DeviceCredential }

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
 * The authenticators one [LockChoice] allows, pure and Android-free (the constants are plain ints) so
 * a JVM test can pin each choice's bitmask without an Android runtime.
 */
internal fun authenticatorsFor(choice: LockChoice): Int = when (choice) {
    LockChoice.AnyAvailable -> BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    LockChoice.StrongBiometric -> BiometricManager.Authenticators.BIOMETRIC_STRONG
    LockChoice.WeakBiometric -> BiometricManager.Authenticators.BIOMETRIC_WEAK
    LockChoice.DeviceCredential -> BiometricManager.Authenticators.DEVICE_CREDENTIAL
}

/** Android refuses a prompt that is BOTH device-credential and has a negative button. */
internal fun promptNeedsNegativeButton(choice: LockChoice): Boolean =
    (authenticatorsFor(choice) and BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0

/** The stored string is the enum name; anything unknown reads back as [LockChoice.AnyAvailable]. */
internal fun lockChoiceOf(raw: String?): LockChoice =
    LockChoice.entries.firstOrNull { it.name == raw } ?: LockChoice.AnyAvailable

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

    /**
     * Whether the phone can satisfy the chosen lock: [LockChoice.AnyAvailable] when any of the three
     * methods is enrolled, the other three only when their own method is.
     */
    fun choiceUsable(context: Context, choice: LockChoice): Boolean {
        val status = methodsAvailable(context)
        return when (choice) {
            LockChoice.AnyAvailable -> status.values.any { it == BiometricManager.BIOMETRIC_SUCCESS }
            LockChoice.StrongBiometric ->
                status[AuthMethod.StrongBiometric] == BiometricManager.BIOMETRIC_SUCCESS
            LockChoice.WeakBiometric ->
                status[AuthMethod.WeakBiometric] == BiometricManager.BIOMETRIC_SUCCESS
            LockChoice.DeviceCredential ->
                status[AuthMethod.DeviceCredential] == BiometricManager.BIOMETRIC_SUCCESS
        }
    }

    fun buildPromptInfo(
        choice: LockChoice,
        title: String = DEFAULT_TITLE,
        subtitle: String = DEFAULT_SUBTITLE,
    ): BiometricPrompt.PromptInfo {
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticatorsFor(choice))
        // A negative button is added only when the mask carries no DEVICE_CREDENTIAL, which Android
        // refuses to combine with one.
        if (promptNeedsNegativeButton(choice)) {
            builder.setNegativeButtonText(NEGATIVE_BUTTON_TEXT)
        }
        return builder.build()
    }

    companion object {

        /**
         * True while the app waits for a result from an external picker it launched itself
         * (SAF/OpenDocument). Measured on the owner's handset 2026-10-20: that picker puts the
         * activity through onStop, the lock rose over the scan flow, and a gallery pick was
         * interrupted. A picker is part of our own flow, not a background excursion, so the lock
         * gate stands down for exactly this round trip and for nothing else.
         */
        @Volatile
        private var externalPickerInFlight = false

        fun beginExternalPicker() { externalPickerInFlight = true }

        fun endExternalPicker() { externalPickerInFlight = false }

        fun isWaitingForExternalPicker(): Boolean = externalPickerInFlight
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        const val DEFAULT_TITLE = "قفل برنامه"
        const val DEFAULT_SUBTITLE = "تأیید هویت با اثر انگشت یا رمز گوشی برای ورود"
        const val LOCK_SCREEN_PROMPT = "ریال‌خوان قفل است"
        const val UNLOCK_BUTTON_TEXT = "باز کردن با اثر انگشت یا رمز"

        /** The decline label; only the biometric-only choices get it (see [promptNeedsNegativeButton]). */
        const val NEGATIVE_BUTTON_TEXT = "انصراف"

        private val defaultInstance = AppLockManager()

        val isUnlocked: StateFlow<Boolean> get() = defaultInstance.isUnlocked

        fun unlock() = defaultInstance.unlock()
        fun lock() = defaultInstance.lock()
        fun isLocked(appLockEnabled: Boolean): Boolean = defaultInstance.isLocked(appLockEnabled)

        fun canAuthenticate(context: Context): Int = defaultInstance.canAuthenticate(context)
        fun isAuthenticationAvailable(context: Context): Boolean = defaultInstance.isAuthenticationAvailable(context)
        fun methodsAvailable(context: Context): Map<AuthMethod, Int> = defaultInstance.methodsAvailable(context)

        fun choiceUsable(context: Context, choice: LockChoice): Boolean =
            defaultInstance.choiceUsable(context, choice)

        fun buildPromptInfo(
            choice: LockChoice,
            title: String = DEFAULT_TITLE,
            subtitle: String = DEFAULT_SUBTITLE,
        ): BiometricPrompt.PromptInfo = defaultInstance.buildPromptInfo(choice, title, subtitle)
    }
}
