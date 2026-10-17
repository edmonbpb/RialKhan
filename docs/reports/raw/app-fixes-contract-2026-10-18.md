# Contract: four app fixes (2026-10-18)

Read this before editing. It fixes the exact names every agent must use so the two
file-sets compile together. Do NOT run Gradle or touch a device; the controller owns builds.

## 1. Gemini chat gated by a Google session
Behaviour: in the Assistant tab, when there is no Google session, show a sign-in card and
disable the composer. After sign-in, the chat works as today.
- Reuse the existing `GoogleSignInControl` composable, moved verbatim out of
  `SettingsScreen.kt` (around line 942) into a new shared file
  `app/src/main/java/com/rialkhan/app/ui/components/GoogleSignInControl.kt`, made `internal`.
- Gate in `AssistantScreen` on `viewModel.accessState` + `viewModel.driveAccountName`
  (both already public). Blank address == no session.
- The transport still needs a key: user key from settings if present, else the packaged
  `BuildConfig.GEMINI_API_KEY`. Login is necessary, not a replacement for a key.

## 2. Only the pressed backup row spins
Root cause: one shared flag `_isBackupBusy` (MainViewModel.kt:333) and every `BackupButton`
gets `busy = busy`.
Required MainViewModel API (agent A implements, agent B consumes):
```kotlin
enum class BackupAction { LocalWrite, LocalRestore, DriveSend, DriveRestore }

val runningBackup: StateFlow<BackupAction?>   // null == nothing running
```
Rules:
- Keep `_isBackupBusy` and its two lines `_isBackupBusy.value = true` / `= false` inside
  `runBackup` EXACTLY as they are (source-text tests read those lines).
- `runBackup(action: BackupAction)` additionally sets `_runningBackup.value = action` at the
  start and `= null` at the end. Update all four call sites: `exportBackupLocally`,
  `restoreBackupLocally`, `restoreBackupFromDrive`, and the push inside `pushBackupToDrive`.
- `publishDriveSend(phase)`: `_runningBackup.value = BackupAction.DriveSend.takeIf { state.busy }`.
- `isBackupBusy` stays for the auto-lane gate; do not change `runOneAutoBackupTick`.

## 3. Dedicated «امنیت» Settings tab
Agreed API on `AppLockManager` (agent A implements, agent B consumes):
```kotlin
enum class AuthMethod { StrongBiometric, WeakBiometric, DeviceCredential }

// code is a BiometricManager.BIOMETRIC_* constant; BIOMETRIC_SUCCESS means available+enrolled
fun methodsAvailable(context: Context): Map<AuthMethod, Int>
```
- `SettingsTabs` becomes five entries, «امنیت» appended last.
- `when (selectedTab)` gets explicit branches; index 4 routes to a new `SecurityTab`.
- Move the existing lock `SectionCard` out of `AppearanceTab` into `SecurityTab`.
- `SecurityTab` lists each method with available / not-available, and keeps the existing
  guidance line when nothing is available.

## 4. One-time security suggestion
Agreed API:
- `AppPreferences.appLockSuggestionShown: Boolean = false` (ThemePreferencesManager.kt).
- `MainViewModel.markAppLockSuggestionShown()`.
Trigger: first app launch OR first Google login, whichever comes first. Show once when the
lock is off, the flag is false, and at least one auth method is available. Both dialog
buttons set the flag.

## Disjoint file ownership
- Agent A: `MainViewModel.kt`, `ThemePreferencesManager.kt`, `AppLockManager.kt`, unit tests.
- Agent B: `SettingsScreen.kt`, `AssistantScreen.kt`, `MainActivity.kt`,
  `ui/components/GoogleSignInControl.kt`.
- Reviewer: read-only audit of the diff against this contract.

## String integrity
Every Persian edit must pass `python tools/rtl_integrity.py <file>`; a result of
`0 finding(s) in N file(s)` is the only proof of a clean write.
