package com.rialkhan.app.util

import androidx.biometric.BiometricManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Security tab lets the user pick a [LockChoice]; the two pure rules behind the prompt are
 * [authenticatorsFor] and [promptNeedsNegativeButton], and [lockChoiceOf] is how the stored name is
 * read back. All three are Android-free (the `BiometricManager.Authenticators` constants are Java
 * `static final int`, the same reason `AuthMethodStatusTest` and `AppLockManagerTest` can read them),
 * so a plain JVM test pins them without an Android runtime.
 */
class LockChoiceMappingTest {

    @Test
    fun eachChoiceMapsToItsOwnAuthenticators() {
        assertEquals(
            "AnyAvailable is today's behaviour: strong biometric OR device credential",
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            authenticatorsFor(LockChoice.AnyAvailable),
        )
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG,
            authenticatorsFor(LockChoice.StrongBiometric),
        )
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_WEAK,
            authenticatorsFor(LockChoice.WeakBiometric),
        )
        assertEquals(
            BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            authenticatorsFor(LockChoice.DeviceCredential),
        )
    }

    @Test
    fun negativeButtonOnlyForBiometricOnlyChoices() {
        assertFalse(
            "AnyAvailable carries DEVICE_CREDENTIAL, so Android forbids a negative button",
            promptNeedsNegativeButton(LockChoice.AnyAvailable),
        )
        assertFalse(
            "DeviceCredential carries DEVICE_CREDENTIAL, so Android forbids a negative button",
            promptNeedsNegativeButton(LockChoice.DeviceCredential),
        )
        assertTrue(
            "StrongBiometric has no DEVICE_CREDENTIAL, so it needs a negative button",
            promptNeedsNegativeButton(LockChoice.StrongBiometric),
        )
        assertTrue(
            "WeakBiometric has no DEVICE_CREDENTIAL, so it needs a negative button",
            promptNeedsNegativeButton(LockChoice.WeakBiometric),
        )
    }

    @Test
    fun unknownStoredNameReadsBackAsAnyAvailable() {
        assertEquals(LockChoice.AnyAvailable, lockChoiceOf("nonsense"))
        assertEquals(LockChoice.AnyAvailable, lockChoiceOf(null))
        assertEquals(LockChoice.AnyAvailable, lockChoiceOf(""))
    }

    @Test
    fun everyChoiceNameRoundTrips() {
        for (choice in LockChoice.entries) {
            assertEquals(choice, lockChoiceOf(choice.name))
        }
    }
}
