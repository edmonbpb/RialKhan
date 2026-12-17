# Local-only backup (disable Google Drive + Firebase) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax. Agents MUST NOT run Gradle or touch a device — the controller runs every build/test and makes every commit.

**Goal:** RialKhan opens without sign-in and uses only local backup; the Google Drive / Firebase lane is disabled behind one compile-time switch (code and dependencies are kept, not deleted, so it can be re-enabled later).

**Architecture:** Add one switch, `CloudFeatures.ENABLED = false`. When off: (1) the app entry skips `AccountGate` and renders the shell directly; (2) the Settings "backup" tab shows only the local card; (3) `MainViewModel`'s Drive entry points and the B-53 auto-backup tick become inert. Nothing in the Drive/Firebase code is removed and no dependency is dropped.

**Tech Stack:** Kotlin, Jetpack Compose, Room, JUnit (JVM tests only).

**Spec / decision:** The user's decision on 2026-12-16 (this session): backup = phone local storage only; Google Drive section disabled "for now", possibly re-enabled later; no server and no website. Original cloud design for reference: `docs/superpowers/specs/2026-10-05-google-drive-sync-design.md`.

## Global Constraints

- Keep the Drive/Firebase **code and dependencies**; disable at runtime only. Reversible by flipping the switch.
- Do NOT touch the scan lane (Gemini online / Gemma offline / dual-witness) or the live-voice lane.
- Keep the app lock (`LockScreen`, `AppLockManager`, biometric) exactly as it is.
- Persian copy must stay RTL-correct: `python tools/rtl_integrity.py` must report 0 findings.
- Agents do not run Gradle/device; the controller builds, runs the JVM suite, commits one commit per task, and verifies every claim against disk.
- One read-only reviewer per delivery.

## File Structure

Create:
- `app/src/main/java/com/rialkhan/app/util/CloudFeatures.kt` — the single switch + the two pure decision helpers (flagged/off behaviour lives here so it is testable without Android).
- `app/src/test/java/com/rialkhan/app/util/CloudFeaturesTest.kt`
- `app/src/test/java/com/rialkhan/app/ui/screens/BackupTabVisibilityTest.kt`
- `app/src/test/java/com/rialkhan/app/ui/viewmodel/CloudOffBackupTest.kt`

Modify:
- `app/src/main/java/com/rialkhan/app/MainActivity.kt` — entry at `:164-167`.
- `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt` — `BackupTab` at `:952`, Google card at `:1014`.
- `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` — `pushBackupToDrive`, `runBackup` (`:1383`), `autoBackupTick` (`:553`), `setAutoDriveBackupEnabled`.
- `docs/site/**`, `SPEC.md`, `PRD.md`, `TASKS.md`, `TEST_PLAN.md`, `README.md`, `docs/ISSUES.md` — copy that claims Drive/cloud backup.

Untouched on purpose: `auth/CloudBackupEngine.kt`, `auth/GoogleDriveSyncManager.kt`, `auth/GoogleDriveTokenSource.kt`, `auth/account/**`, `ui/account/**`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/proguard-rules.pro`.

---

### Task 1: One switch, and the app opens without sign-in

**Files:**
- Create: `app/src/main/java/com/rialkhan/app/util/CloudFeatures.kt`
- Modify: `app/src/main/java/com/rialkhan/app/MainActivity.kt:163-169` — entry: `LockScreen` / `showsAccountGate()` / `AccountGate` / `RialKhanMainApp`
- Test: `app/src/test/java/com/rialkhan/app/util/CloudFeaturesTest.kt`

**Interfaces:**
- Produces: `object CloudFeatures { const val ENABLED: Boolean }` and `fun showsAccountGate(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean`.

- [x] **Step 1: Write the failing test**

```kotlin
package com.rialkhan.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudFeaturesTest {
    @Test fun `the cloud lane ships off`() {
        assertFalse(CloudFeatures.ENABLED)
    }

    @Test fun `with the lane off the entry never shows the account gate`() {
        assertFalse(showsAccountGate(cloudEnabled = false))
    }

    @Test fun `with the lane on the entry still shows the account gate`() {
        assertTrue(showsAccountGate(cloudEnabled = true))
    }
}
```

- [x] **Step 2: Run test to verify it fails** — Run: `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.util.CloudFeaturesTest"` → FAIL (unresolved `CloudFeatures`). (Controller runs this.)

- [x] **Step 3: Write minimal implementation**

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

Then edit `MainActivity.kt` `:164-167` from:

```kotlin
                        LockScreen(onUnlockClick = { showBiometricPrompt(choice) })
                    } else {
                        AccountGate(viewModel = viewModel)
                    }
```

to:

```kotlin
                        LockScreen(onUnlockClick = { showBiometricPrompt(choice) })
                    } else if (showsAccountGate()) {
                        AccountGate(viewModel = viewModel)
                    } else {
                        RialKhanMainApp(viewModel = viewModel)
                    }
```

(Add `import com.rialkhan.app.util.showsAccountGate`.)

- [x] **Step 4: Run test to verify it passes** — `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.util.CloudFeaturesTest"` → PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/rialkhan/app/util/CloudFeatures.kt \
        app/src/main/java/com/rialkhan/app/MainActivity.kt \
        app/src/test/java/com/rialkhan/app/util/CloudFeaturesTest.kt
git commit -m "feat(backup): add cloud switch and open the app without the sign-in gate"
```

---

### Task 2: Settings backup tab shows only the local card when the switch is off

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt` (`BackupTab` `:952`; Google card `:1014-…`)
- Test: `app/src/test/java/com/rialkhan/app/ui/screens/BackupTabVisibilityTest.kt`

**Interfaces:**
- Consumes: `CloudFeatures.ENABLED` (Task 1).
- Produces: `enum class BackupCard { Local, GoogleDrive }` and `fun visibleBackupCards(cloudEnabled: Boolean = CloudFeatures.ENABLED): List<BackupCard>`.

- [x] **Step 1: Write the failing test**

```kotlin
package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTabVisibilityTest {
    @Test fun `with the cloud lane off only the local card shows`() {
        assertEquals(listOf(BackupCard.Local), visibleBackupCards(cloudEnabled = false))
    }

    @Test fun `with the cloud lane on both cards show`() {
        assertEquals(listOf(BackupCard.Local, BackupCard.GoogleDrive), visibleBackupCards(cloudEnabled = true))
    }
}
```

- [x] **Step 2: Run test to verify it fails** — `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.ui.screens.BackupTabVisibilityTest"` → FAIL (unresolved `BackupCard`).

- [x] **Step 3: Write minimal implementation** — in `SettingsScreen.kt` add near `BackupTab`:

```kotlin
enum class BackupCard { Local, GoogleDrive }

/** Which backup cards the tab draws. The local card is always drawn; the Google card is the lane. */
fun visibleBackupCards(cloudEnabled: Boolean = CloudFeatures.ENABLED): List<BackupCard> =
    if (cloudEnabled) listOf(BackupCard.Local, BackupCard.GoogleDrive) else listOf(BackupCard.Local)
```

Then in `BackupTab`, keep the `SettingsCard(title = "پشتیبانگیری محلی", …)` block unchanged, and wrap the whole `SettingsCard(title = "حساب گوگل و Drive", …)` block (from `:1014` to its close) — plus its `LaunchedEffect(driveConsent)` and the Drive-only notices — inside:

```kotlin
        if (BackupCard.GoogleDrive in visibleBackupCards()) {
            // … the existing "حساب گوگل و Drive" SettingsCard and its Drive rows, unchanged …
        }
```

Do not change the local card, its buttons, or the local banner.

- [x] **Step 4: Run test to verify it passes** — `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.ui.screens.BackupTabVisibilityTest"` → PASS. Also run the existing `LocalBackupBannerStaysWithItsCardTest` → still PASS.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt \
        app/src/test/java/com/rialkhan/app/ui/screens/BackupTabVisibilityTest.kt
git commit -m "feat(backup): hide the Google Drive card in Settings when the cloud switch is off"
```

---

### Task 3: ViewModel — the cloud lane is inert when the switch is off

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` (`pushBackupToDrive`; `runBackup` `:1383`; `autoBackupTick` `:553`; `setAutoDriveBackupEnabled`)
- Test: `app/src/test/java/com/rialkhan/app/ui/viewmodel/CloudOffBackupTest.kt`

**Interfaces:**
- Consumes: `CloudFeatures.ENABLED` (Task 1).
- Produces: `fun cloudBackupAllowed(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean`.

- [x] **Step 1: Write the failing test**

```kotlin
package com.rialkhan.app.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudOffBackupTest {
    @Test fun `with the cloud lane off no cloud backup is allowed`() {
        assertFalse(cloudBackupAllowed(cloudEnabled = false))
    }

    @Test fun `with the cloud lane on cloud backup is allowed`() {
        assertTrue(cloudBackupAllowed(cloudEnabled = true))
    }
}
```

- [x] **Step 2: Run test to verify it fails** — `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.ui.viewmodel.CloudOffBackupTest"` → FAIL.

- [x] **Step 3: Write minimal implementation** — in `MainViewModel.kt`:

```kotlin
/** The Drive lane answers only when the cloud switch is on. Local backup is never gated by this. */
fun cloudBackupAllowed(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled
```

Then guard the three cloud entry points (add an early return, no behaviour change otherwise):
- `fun pushBackupToDrive(...)`: `if (!cloudBackupAllowed()) return` at the top.
- `private fun runBackup(action, block)`: `if (action == BackupAction.DriveSend || action == BackupAction.DriveRestore) { if (!cloudBackupAllowed()) return }` (local actions `LocalWrite`/`LocalRestore` are unaffected).
- `val autoBackupTick`: when `!cloudBackupAllowed()`, emit `AutoBackupTick.NotRunning` and stop (no `delay` loop).
- `fun setAutoDriveBackupEnabled(enabled)`: `if (!cloudBackupAllowed()) return`.

Do not change the local export/restore functions (`exportBackupLocally`, `restoreBackupLocally`).

- [x] **Step 4: Run test to verify it passes** — `./gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.ui.viewmodel.CloudOffBackupTest"` → PASS. Controller also runs the full `:app:testDebugUnitTest` suite.

- [x] **Step 5: Commit**

```bash
git add app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt \
        app/src/test/java/com/rialkhan/app/ui/viewmodel/CloudOffBackupTest.kt
git commit -m "feat(backup): make the Drive backup lane inert when the cloud switch is off"
```

---

### Task 4: Copy, docs, and legal site reflect local-only reality

**Files:**
- Modify: `docs/site/public/index.html`, `docs/site/public/privacy.html`, `docs/site/public/terms.html`, `docs/site/home-fa.txt`, `docs/site/privacy-fa.txt`, `docs/site/terms-fa.txt`
- Modify: `SPEC.md`, `PRD.md`, `TASKS.md`, `TEST_PLAN.md`, `README.md`, `docs/ISSUES.md`
- Test: none new — `python tools/rtl_integrity.py` stays at 0 findings.

**Interfaces:** none.

- [x] **Step 1: Rewrite the site copy** — in `docs/site/**`, remove every claim that data is backed up to the user's Google Drive / that Firebase keeps an email, and replace it with: data stays on the phone; backup is a local file the user can keep; there is no account and no server. Keep the section that says all screens open without a Google account. Keep the Persian RTL structure; run `python tools/rtl_integrity.py` after editing.

- [x] **Step 2: Update the repo docs** — in `SPEC.md`, `PRD.md`, `TASKS.md`, `TEST_PLAN.md`, `README.md`, `docs/ISSUES.md`, change the Google Drive / Firebase / cloud-backup rows to state the lane is disabled (`CloudFeatures.ENABLED = false`) and local-only is the shipped behaviour. Record the still-open scan/voice items unchanged.

- [x] **Step 3: Verify** — `python tools/rtl_integrity.py` → 0 findings. (Controller redeploys the Cloudflare Pages site only if the user asks; the repo change alone does not publish.)

- [x] **Step 4: Commit**

```bash
git add docs/site SPEC.md PRD.md TASKS.md TEST_PLAN.md README.md docs/ISSUES.md
git commit -m "docs: describe the app as local-only backup with the Drive lane disabled"
```

---

## Self-Review

- **Spec coverage:** app opens without sign-in → Task 1; Drive section disabled → Tasks 2–3; local-only backup wording → Task 4; Gemini/scan/voice untouched → Global Constraints; keep code/deps for later → Global Constraints.
- **Placeholder scan:** every code step carries real code or an exact wrap/clause at a named line; no TBD.
- **Type consistency:** `CloudFeatures.ENABLED`, `showsAccountGate`, `visibleBackupCards`, `cloudBackupAllowed` are defined once and consumed with the same names.
- **Not covered on purpose (call out to the user):** the still-valid device checks (Q1 keystore for a signed APK; Q4 tracking-code/store/date display; Q5 amount without a second witness; Q6 live-voice noise filter; Q7 on-device Gemma / AndroidTest) are behaviour items, not part of this toggle — they keep their own tasks.
