# Biometric & Device Credential App Lock Contract (2026-10-17)

## 1. Goal and Requirements
Support application-level security locking using whatever authentication methods the user's Android device supports:
- Strong Biometrics (Fingerprint / Face unlock via `BiometricManager.Authenticators.BIOMETRIC_STRONG`)
- Device Credential fallback (PIN / Pattern / Password via `BiometricManager.Authenticators.DEVICE_CREDENTIAL`)
- Toggle switch in Settings under Appearance/Security ("قفل برنامه با اثر انگشت یا رمز گوشی"), default false.
- When enabled:
  - Cold launch starts locked.
  - While locked, a `LockScreen` is drawn covering the UI (no financial data or history visible).
  - Clicking "باز کردن قفل" or on launch/resume opens `BiometricPrompt`.
  - Successful authentication unlocks the app for the current session.
  - When returning from background after leaving foreground, if lock is enabled, app locks again.

## 2. Technical Invariants
1. `BiometricPrompt.PromptInfo.Builder`:
   - Must use `.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)`.
   - Must NOT call `.setNegativeButtonText()` when `DEVICE_CREDENTIAL` is allowed (Android throws `IllegalArgumentException` if both are set).
2. `MainActivity`:
   - Must extend `androidx.fragment.app.FragmentActivity` (which extends `ComponentActivity`), required by `BiometricPrompt`.
3. Persian strings:
   - Spliced or loaded cleanly without invalid Unicode escapes.
   - Title: "قفل برنامه"
   - Subtitle: "تأیید هویت با اثر انگشت یا رمز گوشی برای ورود"
   - Lock screen prompt: "ریال‌خوان قفل است"
   - Button: "باز کردن با اثر انگشت یا رمز"

## 3. Disjoint Agent Responsibilities

### Agent 1 (Data & Core Lock Manager)
**Owns:**
- `app/src/main/java/com/rialkhan/app/util/ThemePreferencesManager.kt`
  - In `AppPreferences`: add `val appLockEnabled: Boolean = false`
  - In `ThemePreferencesManager`: add `KEY_APP_LOCK_ENABLED = "app_lock_enabled"` to read/write.
- `app/src/main/java/com/rialkhan/app/util/AppLockManager.kt` (new file)
  - Helper functions to query biometric capability (`canAuthenticate`), create `PromptInfo`, and manage in-memory `isLocked` state.
- `app/src/test/java/com/rialkhan/app/util/AppLockManagerTest.kt` (new test)
  - Unit tests verifying lock state transitions and preference integration.

### Agent 2 (UI Integration)
**Owns:**
- `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt`
  - Wire `appLockEnabled` preference and `isAppLocked` flow.
  - Expose `setAppLockEnabled(Boolean)` and `unlockApp()`.
- `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt`
  - In `AppearanceTab`: add a `SectionCard` for "امنیت و قفل برنامه" with `Switch(checked = prefs.appLockEnabled, onCheckedChange = { ... })`.
- `app/src/main/java/com/rialkhan/app/MainActivity.kt`
  - Extend `FragmentActivity`.
  - When `isAppLocked` is true, render a Compose `LockScreen` with biometric unlock button and trigger `showBiometricPrompt()`.
  - On `onPause` / `onStop` / `onResume`, maintain lock lifecycle when `appLockEnabled` is active.

### Reviewer Agent
**Owns:**
- Read-only audit of the diff and compliance with this contract.

### Controller (Me)
- Update `app/build.gradle.kts` if needed (already on classpath).
- Compile, execute unit tests and androidTest with Gradle.
- Verify on real device `R58X30GS9QJ`.
