# Contract: let the user choose which lock the app uses (2026-10-18)

Read this before editing. Repo root: C:\Users\edmon\Desktop\rial kahn repo-qoder.
The owner asked: "کاربر باید آزاد باشه که بین هر قفلی که بخواد تعیین کنه برای برنامه".
So the Security tab must let the user PICK the lock, not just switch a lock on.

## Model
`AuthMethod` (existing) keeps reporting availability. A new choice type is added:

```kotlin
// AppLockManager.kt
enum class LockChoice { AnyAvailable, StrongBiometric, WeakBiometric, DeviceCredential }
```

Its authenticator mapping (pure, must be exactly this):
```kotlin
internal fun authenticatorsFor(choice: LockChoice): Int = when (choice) {
    LockChoice.AnyAvailable   -> BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                 BiometricManager.Authenticators.DEVICE_CREDENTIAL
    LockChoice.StrongBiometric -> BiometricManager.Authenticators.BIOMETRIC_STRONG
    LockChoice.WeakBiometric   -> BiometricManager.Authenticators.BIOMETRIC_WEAK
    LockChoice.DeviceCredential-> BiometricManager.Authenticators.DEVICE_CREDENTIAL
}

/** Android refuses a prompt that is BOTH device-credential and has a negative button. */
internal fun promptNeedsNegativeButton(choice: LockChoice): Boolean =
    (authenticatorsFor(choice) and BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0

/** The stored string is the enum name; anything unknown reads back as AnyAvailable. */
internal fun lockChoiceOf(raw: String?): LockChoice =
    LockChoice.entries.firstOrNull { it.name == raw } ?: LockChoice.AnyAvailable
```

## AppLockManager API (agent A implements; agent B consumes)
Replace the old no-arg `buildPromptInfo(title, subtitle)` (MainActivity is its only caller):
```kotlin
fun choiceUsable(context: Context, choice: LockChoice): Boolean
fun buildPromptInfo(
    choice: LockChoice,
    title: String = DEFAULT_TITLE,
    subtitle: String = DEFAULT_SUBTITLE,
): BiometricPrompt.PromptInfo
// build: setTitle, setSubtitle, setAllowedAuthenticators(authenticatorsFor(choice)),
// and ONLY when promptNeedsNegativeButton(choice) also .setNegativeButtonText(NEGATIVE_BUTTON_TEXT)
const val NEGATIVE_BUTTON_TEXT = "انصراف"
```
`choiceUsable`: `AnyAvailable` is usable when ANY of the three codes is BIOMETRIC_SUCCESS;
the other three are usable when their own code is BIOMETRIC_SUCCESS.

## Preferences (agent A)
- `AppPreferences.appLockMethod: String = LockChoice.AnyAvailable.name`
- key `KEY_APP_LOCK_METHOD = "app_lock_method"`, read in `read()`, written in `write()`.
- `MainViewModel`: `fun setAppLockMethod(raw: String) { updatePrefs { it.copy(appLockMethod = raw) } }`.

## UI (agent B)
- `SettingsScreen.SecurityTab`: the "روشهای تأیید هویت" rows become SELECTABLE (a radio/tick on
  each row) using `LockChoice` + `AppLockManager.methodsAvailable`. Available rows are tappable and
  call `viewModel.setAppLockMethod(choice.name)`; unavailable rows stay listed with «در دسترس نیست»
  and are not selectable. Add an explicit first row for `LockChoice.AnyAvailable` labelled
  «هر روش در دسترس» (today's behaviour, the default). Mark the current `prefs.appLockMethod` as
  selected.
- `MainActivity`: read `val choice = lockChoiceOf(prefs.appLockMethod)`; compute
  `val choiceUsable = remember(choice) { AppLockManager.choiceUsable(context, choice) }`.
  Show the lock screen only when `isAppLocked && choiceUsable` (so a choice the phone cannot
  satisfy never locks the owner out). `showBiometricPrompt()` must call
  `AppLockManager.buildPromptInfo(choice)`.

## Tests (agent A)
JVM test pinning `authenticatorsFor` and `promptNeedsNegativeButton` for all four choices, and
`lockChoiceOf` falling back to AnyAvailable on an unknown string. These are pure and must not need
an Android runtime.

## Disjoint ownership
- Agent A: `AppLockManager.kt`, `ThemePreferencesManager.kt`, `MainViewModel.kt`, JVM tests.
- Agent B: `SettingsScreen.kt`, `MainActivity.kt`.
- No Gradle, no adb, no device by either agent.

## String integrity
`python tools/rtl_integrity.py <file>` after every Persian edit; report the result line.
