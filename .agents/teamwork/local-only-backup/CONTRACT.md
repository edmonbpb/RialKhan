# Local-only backup (disable Drive + Firebase) — Team Contract (Tasks 1–4)

Authoritative plan: `docs/superpowers/plans/2026-12-16-local-only-backup.md`
Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder` — branch `master`, base commit `c658f18`.
Read the plan file first. This contract fixes the exact symbols, file ownership, and rules the plan
leaves implicit; where the two disagree, this contract wins on names/paths and the plan wins on intent.

## Rules for every implementer (mandatory)

1. Edit ONLY the files listed under "Your task" in the dispatch prompt. Do not create or modify anything else.
2. Do NOT run Gradle, adb, any build/test command, or any git command (no commit, no add, no stash). The controller builds, runs JVM tests, and makes one commit per task.
3. Do NOT touch: the scan lane (Gemini online / Gemma offline / dual-witness), the live-voice lane, `LockScreen` / `AppLockManager` / biometric code, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/proguard-rules.pro`, `auth/CloudBackupEngine.kt`, `auth/GoogleDriveSyncManager.kt`, `auth/GoogleDriveTokenSource.kt`, `auth/account/**`, `ui/account/**`. Do not remove dependencies or Drive/Firebase code.
4. Keep existing comments and existing source strings intact unless the task says to change them —
   some JVM tests pin exact source lines in `MainViewModel.kt` (`BackupActionSelectionTest`,
   `DriveSendBusyStateTest`): the lines `autoBackupHalted = false` and `publishDriveSend(DriveSendPhase.Pressed)`
   and the `driveSendStateFor` / `BackupAction.DriveSend.takeIf { … }` lines must stay byte-identical.
5. Persian copy: no new user-visible Persian text unless the task says so. Where you add comment text,
   write English. Never put `File.kt:123` line pointers in comments or docs — name symbols/files only.
6. Use the project's existing file encoding (UTF-8, LF line endings preserved by the edit tool).
7. Final report (short): files changed, everything you could not do. The controller verifies against disk.

## Shared interfaces (created in Task 1; consumed by Tasks 2 and 3)

File `app/src/main/java/com/rialkhan/app/util/CloudFeatures.kt`, package `com.rialkhan.app.util`:

```kotlin
package com.rialkhan.app.util

/**
 * The single switch for the Google Drive + Firebase lane. `false` ships a local-only app:
 * no sign-in gate, no cloud backup. The lane's code and dependencies stay in the tree; flip this
 * to `true` to bring it back. See docs/superpowers/plans/2026-12-16-local-only-backup.md.
 */
object CloudFeatures {
    const val ENABLED: Boolean = false
}

/** The entry composable opens the shell without a gate whenever the cloud lane is off. */
fun showsAccountGate(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled
```

- Task 2 produces in `ui/screens/SettingsScreen.kt`, package `com.rialkhan.app.ui.screens`:
  `enum class BackupCard { Local, GoogleDrive }` and
  `fun visibleBackupCards(cloudEnabled: Boolean = CloudFeatures.ENABLED): List<BackupCard>`.
- Task 3 produces in `ui/viewmodel/MainViewModel.kt`, package `com.rialkhan.app.ui.viewmodel`:
  `fun cloudBackupAllowed(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled`.

Every consumer imports `com.rialkhan.app.util.CloudFeatures` (`showsAccountGate` is in the same package as
`CloudFeatures`, so `MainActivity` — package `com.rialkhan.app` — needs
`import com.rialkhan.app.util.showsAccountGate`).

## File ownership (disjoint across tasks)

| Task | Owns (create/modify) | Commit message (controller) |
|---|---|---|
| 1 | `app/src/main/java/com/rialkhan/app/util/CloudFeatures.kt` (new), `app/src/main/java/com/rialkhan/app/MainActivity.kt`, `app/src/test/java/com/rialkhan/app/util/CloudFeaturesTest.kt` (new) | `feat(backup): add cloud switch and open the app without the sign-in gate` |
| 2 | `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt`, `app/src/test/java/com/rialkhan/app/ui/screens/BackupTabVisibilityTest.kt` (new) | `feat(backup): hide the Google Drive card in Settings when the cloud switch is off` |
| 3 | `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt`, `app/src/test/java/com/rialkhan/app/ui/viewmodel/CloudOffBackupTest.kt` (new) | `feat(backup): make the Drive backup lane inert when the cloud switch is off` |
| 4 | `docs/site/public/index.html`, `docs/site/public/privacy.html`, `docs/site/public/terms.html`, `docs/site/home-fa.txt`, `docs/site/privacy-fa.txt`, `docs/site/terms-fa.txt`, `SPEC.md`, `PRD.md`, `TASKS.md`, `TEST_PLAN.md`, `README.md`, `docs/ISSUES.md` | `docs: describe the app as local-only backup with the Drive lane disabled` |

Tests are JVM JUnit4 in `app/src/test/java/...`, matching the package of the code they test
(`com.rialkhan.app.util`, `com.rialkhan.app.ui.screens`, `com.rialkhan.app.ui.viewmodel`).

## Task 1 — exact edit points

- `MainActivity.kt` lines 163–167 currently:

```kotlin
                    if (locked) {
                        LockScreen(onUnlockClick = { showBiometricPrompt(choice) })
                    } else {
                        AccountGate(viewModel = viewModel)
                    }
```

  Change the `else` branch to:

```kotlin
                    if (locked) {
                        LockScreen(onUnlockClick = { showBiometricPrompt(choice) })
                    } else if (showsAccountGate()) {
                        AccountGate(viewModel = viewModel)
                    } else {
                        RialKhanMainApp(viewModel = viewModel)
                    }
```

  Add `import com.rialkhan.app.util.showsAccountGate` after the existing
  `import com.rialkhan.app.util.lockChoiceOf`. `RialKhanMainApp(viewModel: MainViewModel)` exists at
  `MainActivity.kt:355`. Do not change `LockScreen` handling, biometric code, or `AccountGate`.

- Test file `app/src/test/java/com/rialkhan/app/util/CloudFeaturesTest.kt` is exactly the plan's
  Task 1 Step 1 test (`the cloud lane ships off`, `with the lane off the entry never shows the account gate`,
  `with the lane on the entry still shows the account gate`).

## Task 2 — exact edit points (actual symbol names, verified on disk)

- `SettingsScreen.kt`: the card composable is named `SectionCard` (not `SettingsCard`).
- Add `import com.rialkhan.app.util.CloudFeatures` to the imports.
- Put `enum class BackupCard { Local, GoogleDrive }` and `fun visibleBackupCards(...)` at top level near
  `BackupTab` (outside the composable, e.g. just above `@Composable private fun BackupTab`), with a short
  KDoc: local card always drawn, Google card is the cloud lane.
- In `private fun BackupTab(viewModel: MainViewModel)`:
  - The local `SectionCard(title = "پشتیبان‌گیری محلی", …)` block and the `outcome?.let { result -> ... }`
    banner below it stay byte-identical and in that order.
  - Wrap ONLY the Google `SectionCard(title = "حساب گوگل و Drive", …)` block (starts around line 1013, ends at
    its closing `}` around line 1084) AND the `LaunchedEffect(driveConsent) { … }` block (lines 982–987)
    inside:

```kotlin
        if (BackupCard.GoogleDrive in visibleBackupCards()) {
            // existing Google card + LaunchedEffect(driveConsent), unchanged inside
        }
```

  - Leave the `val activity`, `val driveConsent`, `val launchConsent = rememberLauncherForActivityResult(...)`
    declarations where they are (they are still referenced inside the `if`). Leave the account sign-out
    `if (accountState is AccountState.SignedIn) { … }` block and the `if (confirmRestore) { AlertDialog(…) }`
    block after the Google card unchanged and OUTSIDE the new `if` — they must remain after the banner so
    `LocalBackupBannerStaysWithItsCardTest` (banner must not be last, a `SectionCard(` must follow it — the
    wrapped Google card's `SectionCard(` still follows) keeps passing. Do not rename or remove any existing
    Persian strings, `driveAccountLabelFa`, `driveBackupEnabled`, `DriveNoSessionFa`.
- Test file `app/src/test/java/com/rialkhan/app/ui/screens/BackupTabVisibilityTest.kt` is exactly the
  plan's Task 2 Step 1 test.

## Task 3 — exact edit points

- Add `import com.rialkhan.app.util.CloudFeatures` to `MainViewModel.kt` imports.
- Add top-level `fun cloudBackupAllowed(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled`
  in package `com.rialkhan.app.ui.viewmodel` (file `MainViewModel.kt`, near `enum class BackupAction` at line 110).
- Guards (early returns only, nothing else changes):
  - `fun pushBackupToDrive(activity: Activity? = null)` (line 1309): first statement
    `if (!cloudBackupAllowed()) return`. Keep `autoBackupHalted = false` and the following lines unchanged.
  - `private fun runBackup(action: BackupAction, block: suspend () -> SyncOutcome)` (line 1383): first statement
    `if (!cloudBackupAllowed() && (action == BackupAction.DriveSend || action == BackupAction.DriveRestore)) return`
    — local actions `LocalWrite`/`LocalRestore` stay allowed. Do not alter the existing body lines that
    `BackupActionSelectionTest`/`DriveSendBusyStateTest` pin (`autoBackupHalted = false`,
    `publishDriveSend(DriveSendPhase.Pressed)` etc.).
  - `internal val autoBackupTick: StateFlow<AutoBackupTick>` (line 553): when the switch is off, emit
    `AutoBackupTick.NotRunning` once and stop — no `delay` loop. E.g. the `flow { … }` body becomes:

```kotlin
        if (!cloudBackupAllowed()) {
            emit(AutoBackupTick.NotRunning)
            return@flow
        }
        while (true) {
            emit(runOneAutoBackupTick())
            delay(AUTO_BACKUP_TICK_MS)
        }
```

  - `fun setAutoDriveBackupEnabled(enabled: Boolean)` (line 1487): first statement
    `if (!cloudBackupAllowed()) return`.
  - Do NOT change `exportBackupLocally`, `restoreBackupLocally`, `restoreBackupFromDrive` (it routes through
    `runBackup(DriveRestore)` and is therefore already inert), `runOneAutoBackupTick`, or `AutoBackupTick`.
- Test file `app/src/test/java/com/rialkhan/app/ui/viewmodel/CloudOffBackupTest.kt` is exactly the plan's
  Task 3 Step 1 test.

## Task 4 — copy/docs

- `docs/site/**` (6 files): remove every claim that data is backed up to the user's Google Drive or that
  Firebase keeps an email/account. State: data stays on the phone; backup is a local encrypted `.rkb` file
  the user keeps on the device; there is no account, no sign-in, no server. Keep the statement that all
  screens open without a Google account. Keep the existing HTML/CSS structure, Persian RTL markup, and
  the same heading/nav/footer shape; only change the cloud-claim sentences. Keep the privacy policy's
  Gemini-key paragraph and other non-cloud content intact. Do not change `docs/site/public/site.css`.
- Root docs `SPEC.md`, `PRD.md`, `TASKS.md`, `TEST_PLAN.md`, `README.md` and `docs/ISSUES.md`: update the
  Google Drive / Firebase / account / cloud-backup statements to say the lane is disabled behind
  `CloudFeatures.ENABLED = false` and local-only backup is the shipped behaviour; app opens without sign-in.
  Mention only names that exist in code (`CloudFeatures`, `CloudFeatures.kt`, `showsAccountGate`,
  `BackupCard`, `visibleBackupCards`, `cloudBackupAllowed`, existing files/symbols) and no `File.kt:NNN`
  line pointers. Do not change counts of tests/files unless you are told the new numbers in your dispatch.
  Leave scan/voice rows untouched. Persian text must keep the existing RTL-safe style (no mixed-direction
  regressions); the controller runs `python tools/rtl_integrity.py` and expects 0 findings.

## Controller verification (not the agent's job)

After each task: `.\gradlew.bat :app:testDebugUnitTest --offline --no-configuration-cache` and
`.\gradlew.bat :app:lintDebug --offline --no-configuration-cache`; after Task 4 also
`python tools/live_counts.py`; then one commit per task with the message in the table above.
