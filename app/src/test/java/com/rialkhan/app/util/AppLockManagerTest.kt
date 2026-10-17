package com.rialkhan.app.util

import androidx.biometric.BiometricManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [AppLockManager] and [ThemePreferencesManager.KEY_APP_LOCK_ENABLED].
 *
 * Verifies lock state transitions:
 * - Locked when enabled and not unlocked (cold start)
 * - Unlocked after unlock()
 * - Locked again after lock()
 * - Never locked when appLockEnabled is false
 * - Preferences integration and contract constants
 */
class AppLockManagerTest {

    @Test
    fun initiallyLockedWhenAppLockEnabled() {
        val manager = AppLockManager()
        assertFalse("fresh instance starts not unlocked", manager.isUnlocked.value)
        assertTrue("app is locked when feature enabled and unlocked is false", manager.isLocked(appLockEnabled = true))
    }

    @Test
    fun unlockedAfterUnlock() {
        val manager = AppLockManager()
        manager.unlock()
        assertTrue("isUnlocked must be true after unlock()", manager.isUnlocked.value)
        assertFalse("app is not locked when unlocked", manager.isLocked(appLockEnabled = true))
    }

    @Test
    fun lockedAgainAfterLock() {
        val manager = AppLockManager()
        manager.unlock()
        assertTrue(manager.isUnlocked.value)
        manager.lock()
        assertFalse("isUnlocked must be false after lock()", manager.isUnlocked.value)
        assertTrue("app is locked again after lock()", manager.isLocked(appLockEnabled = true))
    }

    @Test
    fun neverLockedWhenAppLockDisabled() {
        val manager = AppLockManager()
        assertFalse("disabled app lock must never report locked", manager.isLocked(appLockEnabled = false))
        manager.unlock()
        assertFalse("disabled app lock must never report locked even when unlocked", manager.isLocked(appLockEnabled = false))
        manager.lock()
        assertFalse("disabled app lock must never report locked after lock()", manager.isLocked(appLockEnabled = false))
    }

    @Test
    fun companionObjectDelegationLifecycle() {
        try {
            AppLockManager.lock()
            assertFalse(AppLockManager.isUnlocked.value)
            assertTrue(AppLockManager.isLocked(appLockEnabled = true))

            AppLockManager.unlock()
            assertTrue(AppLockManager.isUnlocked.value)
            assertFalse(AppLockManager.isLocked(appLockEnabled = true))
        } finally {
            AppLockManager.lock()
        }
    }

    @Test
    fun preferenceDefaultsAndConstants() {
        val defaultPrefs = AppPreferences()
        assertFalse("appLockEnabled defaults to false", defaultPrefs.appLockEnabled)

        val enabledPrefs = AppPreferences(appLockEnabled = true)
        assertTrue("appLockEnabled can be set to true", enabledPrefs.appLockEnabled)

        assertEquals("app_lock_enabled", ThemePreferencesManager.KEY_APP_LOCK_ENABLED)
    }

    @Test
    fun contractAuthenticatorsAndStrings() {
        val expectedAuthenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        assertEquals(expectedAuthenticators, AppLockManager.AUTHENTICATORS)

        assertEquals("قفل برنامه", AppLockManager.DEFAULT_TITLE)
        assertEquals("تأیید هویت با اثر انگشت یا رمز گوشی برای ورود", AppLockManager.DEFAULT_SUBTITLE)
        assertEquals("ریال‌خوان قفل است", AppLockManager.LOCK_SCREEN_PROMPT)
        assertEquals("باز کردن با اثر انگشت یا رمز", AppLockManager.UNLOCK_BUTTON_TEXT)
    }
}
