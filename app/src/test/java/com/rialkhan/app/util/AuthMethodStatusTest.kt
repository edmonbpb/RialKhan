package com.rialkhan.app.util

import androidx.biometric.BiometricManager
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The «امنیت» tab asks [AppLockManager.methodsAvailable] once per method; the mapping that turns the
 * three answers into the tab's rows is [authMethodStatusFor], kept Android-free so a plain JVM test can
 * pin it. `BIOMETRIC_SUCCESS` in a slot means that method is available and enrolled; every other code
 * (no hardware, none enrolled, unavailable) is reported as-is.
 *
 * The three `BiometricManager.BIOMETRIC_*` codes are Java `static final int` constants, so this test
 * inlines them and needs no Android runtime (the same reason `AppLockManagerTest` can read
 * `BIOMETRIC_STRONG` off the same class).
 */
class AuthMethodStatusTest {

    @Test
    fun eachMethodKeepsItsOwnAuthenticatorAnswer() {
        val status = authMethodStatusFor(
            strongCode = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            weakCode = BiometricManager.BIOMETRIC_SUCCESS,
            credentialCode = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
        )

        assertEquals(
            "each method's own canAuthenticate answer must land on its own row",
            mapOf(
                AuthMethod.StrongBiometric to BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                AuthMethod.WeakBiometric to BiometricManager.BIOMETRIC_SUCCESS,
                AuthMethod.DeviceCredential to BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            ),
            status,
        )
    }

    @Test
    fun everyMethodIsReportedExactlyOnce() {
        val status = authMethodStatusFor(
            strongCode = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            weakCode = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            credentialCode = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
        )

        assertEquals(
            "the tab renders one row per method, so the map keys must be all three exactly once",
            AuthMethod.values().toSet(),
            status.keys.toSet(),
        )
    }

    @Test
    fun theSuccessCodeIsTheOneAnAvailableMethodCarries() {
        assertEquals(
            "a single available method reports BIOMETRIC_SUCCESS, not some other truthy code",
            BiometricManager.BIOMETRIC_SUCCESS,
            authMethodStatusFor(BiometricManager.BIOMETRIC_SUCCESS, 999, 999)[AuthMethod.StrongBiometric],
        )
    }
}
