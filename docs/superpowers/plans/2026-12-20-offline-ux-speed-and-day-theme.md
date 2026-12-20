# Offline Advisor UX, Live Download Speed & Day Theme Status Bar Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Polish the offline Gemma advisor (title, LTR English GB values, accurate hardware detection, hide non-downloadable gated models), show real-time download speed in the download manager, and fix the glaring Day theme so it stays calm and never bleeds into the status/notification bar.

**Architecture:** Six surgical, independently testable tasks extending the existing offline and theme layers with zero new dependencies. Pure JVM helpers own size/speed formatting, `DownloadSpeedMeter`, CPU core range parsing, and RAM tolerance rules; Android classes (`DeviceCapabilityInspector`, `ModelDownloadWorker`, `RialKhanTheme`, `MainActivity`, `SettingsScreen`) wire them cleanly.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), WorkManager, JUnit 4 (JVM-pure tests), `compileSdk/targetSdk = 36`, `minSdk = 24`.

**Spec:** Owner feedback from real `SM-A155F` (`R58X30GS9QJ`, SDK 36) testing (2026-12-20):
1. Rename advisor card title to «کدام مدل آفلاین برای گوشی من مناسب است؟».
2. Format GB values inside the advisor card in English digits/LTR so BiDi never scrambles numbers and units.
3. Audit and harden hardware detection accuracy against real Android devices (measured baseline on `SM-A155F`: `MemTotal = 7,864,220 KiB = 8.05 GB`, `MemAvailable = 2,993,452 KiB = 3.07 GB`, `/data = 105.52 GB free / 241.36 GB total`, `8` cores `0-7`, `arm64-v8a`, `MT6789`, SDK `36`).
4. Hide non-directly-downloadable (gated Gemma 3n) models and remove the dead HuggingFace/checksum error from the UI (users must never be burdened with registration or manual checksums).
5. Display real-time download speed in the download manager.
6. Fix Day («روز») mode: replace harsh blinding white surfaces with a calm, standard daylight palette and exclude the status/notification bar so icons stay clearly legible in both Day and Night modes.

## Global Constraints

- `minSdk = 24`, `targetSdk = 36` (Android 15/16 enforces edge-to-edge; status bar exclusion must work via Compose `WindowInsets.statusBars` scrim + `isAppearanceLightStatusBars = false`, not solely `window.statusBarColor`).
- Never invent URLs or SHA-256 checksums for gated Gemma 3n models; keep `GemmaModelCatalog.ALL` and backend `downloadRefusalReasonFa` intact as safety invariants while hiding non-downloadable rows from the UI.
- Preserve Persian RTL rules: never use Arabic `ي` (U+064A), `ك` (U+0643), or `ة` (U+0629); verify `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` → `0 finding(s)`.
- Do not break `modelSizeGiBFa` (still pinned by `OfflineModelUiTest` and `OfflineModelsUiGuardTest`).
- Zero new Gradle dependencies.

## Review Focus

1. **BiDi scrambling of GB values inside RTL Persian cards/sentences**: values like `105.52 GB / 241.36 GB` and inline `8.05 GB` must use ASCII digits wrapped in explicit LTR (`LayoutDirection.Ltr` in `SettingLine` and Unicode LRI/PDI `\u2066...\u2069` inline).
2. **Real 4 GB / 6 GB phones misclassified as `TightRamWarning`**: kernel/GPU/modem carve-outs reduce reported `totalMem` by ~5–10% (e.g., 4 GB phone reports ~3.7–3.9 GB, 6 GB phone ~5.5–5.8 GB). Apply a 10% tolerance (`RAM_USABLE_RATIO_PERCENT = 90`) while still flagging 3 GB phones (~2.8 GB) for 4 GB models.
3. **Speed meter spike when resuming or restarting from zero**: resuming a 1.5 GB `.part` must NOT count those 1.5 GB as downloaded in 1 second, and a server `200 OK` reset (`bytes < lastBytes`) must reset the meter to `0L` rather than showing negative or inflated speed.
4. **Gated Gemma 3n model already sideloaded locally**: hiding non-downloadable models must use `spec.isDirectlyDownloadable || spec.id in installedIds` so normal users never see useless HuggingFace errors, while an already-installed local model remains usable.
5. **Edge-to-edge status bar on SDK 36 vs SDK 24–34**: `RialKhanTheme` must keep status bar icons white (`isAppearanceLightStatusBars = false`) over a dark status-bar strip (`OledDarkBackground`) strictly above `Scaffold`/`TopAppBar` (with `TopAppBar` `windowInsets = WindowInsets(0.dp)` and no double top padding), while navigation bar icon appearance follows `!isDark`.

---

## File Structure

- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt` — `modelSizeGbEn`, `downloadSpeedEn`, `speedBytesPerSecond` on `DownloadProgressSnapshot`, hide non-downloadable models in `buildOfflineModelsUi`, clear speed when not `Running`.
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt` — `parseCpuCoreCount`, `RAM_USABLE_RATIO_PERCENT = 90`, `modelSizeGbEn` + LTR isolate in `summaryReasonFa`/`warningsFa`, safe `StatFs` + `/sys/devices/system/cpu/possible` in `inspect()`.
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt` — pure JVM `DownloadSpeedMeter`.
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt` — `KEY_SPEED_BYTES_PER_SECOND`, wire `DownloadSpeedMeter`, show speed in progress & notification.
- Modify: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` — pass `KEY_SPEED_BYTES_PER_SECOND` from `WorkInfo` into `DownloadProgressSnapshot`.
- Modify: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt` — advisor title, `SettingLine(..., ltrValue = true)`, English GB values in advisor card, remove dead `downloadRefusalReasonFa` UI banner/branch, display live download speed in LTR.
- Modify: `app/src/main/java/com/rialkhan/app/ui/theme/Color.kt`, `app/src/main/java/com/rialkhan/app/ui/theme/ThemeMode.kt`, `app/src/main/java/com/rialkhan/app/ui/theme/Theme.kt`, `app/src/main/java/com/rialkhan/app/MainActivity.kt` — softer glare-free Day palette + dark status-bar exclusion on SDK 24–36.
- Tests: update/extend `OfflineModelUiTest.kt`, `GemmaModelCatalogTest.kt`, `GemmaModelRepositoryTest.kt`, `OfflineModelsUiGuardTest.kt`, `ThemeContractTest.kt`.

---

### Task 1: English GB/speed formatters, live speed state, and hiding non-downloadable models (`OfflineModelUi.kt`)

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt`
- Test: `app/src/test/java/com/rialkhan/app/domain/offline/OfflineModelUiTest.kt`

**Interfaces:**
- Produces:
  - `DownloadProgressSnapshot` gains defaulted `val speedBytesPerSecond: Long = 0L`
  - `fun modelSizeGbEn(sizeBytes: Long): String` (e.g., `"2.48 GB"`, `"8.05 GB"`, ASCII digits, `Locale.US`, decimal GB `1_000_000_000.0`, clamps negative input to `0`)
  - `fun downloadSpeedEn(bytesPerSecond: Long): String?` (`null` when `<= 0L`; `"850 KB/s"` when `< 1_000_000L` using `1_000.0` rounded to integer KB/s with min `1 KB/s`; `"4.2 MB/s"` when `>= 1_000_000L` with `%.1f` in `Locale.US`)
  - `buildOfflineModelsUi(...)` filters `specs` to `spec.isDirectlyDownloadable || spec.id in installedIds`
  - `resolveDownloadSnapshot(...)` zeroes `speedBytesPerSecond` whenever `status != DownloadStatus.Running`

- [ ] **Step 1: Write failing tests in `OfflineModelUiTest.kt`**
  - Update `buildOfflineModelsUiKeepsAllCatalogSpecsInOrderIncludingGatedOnes` → `buildOfflineModelsUiShowsOnlyDownloadableOrInstalledModels`:
    - When `installedIds` is empty, returns only `[ID_GEMMA4_E2B, ID_GEMMA4_E4B]` (excludes `ID_GEMMA3N_E2B` and `ID_GEMMA3N_E4B`).
    - When `ID_GEMMA3N_E2B` is in `installedIds`, it IS included and marked `installed == true`.
  - Adjust existing `buildOfflineModelsUiPassesAdvisoryThroughWithRecommendedFallback` and `buildOfflineModelsUi_marksOnlyRecommendedNotInstalledModel` assertions so they don't expect uninstalled gated models in the output list.
  - Add `modelSizeGbEn_formatsWithAsciiDigitsAndGbUnit`: `2_481_831_936L` → `"2.48 GB"`, `8_052_961_280L` → `"8.05 GB"`, `-10L` → `"0.00 GB"`.
  - Add `downloadSpeedEn_formatsKbAndMbAndHidesZeroOrNegative`: `0L` → `null`, `-5L` → `null`, `512_000L` → `"512 KB/s"`, `1L` → `"1 KB/s"`, `4_250_000L` → `"4.3 MB/s"` (or `"4.2 MB/s"` per IEEE half-even `Locale.US` `%.1f`).
  - Add `resolveDownloadSnapshot_preservesSpeedOnlyWhileRunning`: `Running` with `speedBytesPerSecond = 2_500_000L` keeps `2_500_000L`; `Paused` or `Failed` with non-zero input speed resets `speedBytesPerSecond` to `0L`.

- [ ] **Step 2: Run `OfflineModelUiTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.OfflineModelUiTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [ ] **Step 3: Implement in `OfflineModelUi.kt`**
  - Keep `modelSizeGiBFa` untouched.
  - Add `speedBytesPerSecond: Long = 0L`, `modelSizeGbEn`, `downloadSpeedEn`, filter in `buildOfflineModelsUi`, and speed guard in `resolveDownloadSnapshot`.

- [ ] **Step 4: Run `OfflineModelUiTest` to verify pass**
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt app/src/test/java/com/rialkhan/app/domain/offline/OfflineModelUiTest.kt`
  - `git commit -m "feat(offline): hide non-downloadable models and add English GB/speed formatters"`

---

### Task 2: Accurate hardware detection & English GB copy inside advisor (`DeviceCapabilityInspector.kt`)

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt`
- Test: `app/src/test/java/com/rialkhan/app/domain/offline/GemmaModelCatalogTest.kt`

**Interfaces:**
- Consumes: `modelSizeGbEn` (Task 1), `PersianNumberUtil.toPersianDisplay`.
- Produces:
  - `DeviceCapabilityRules.RAM_USABLE_RATIO_PERCENT = 90`
  - `internal fun parseCpuCoreCount(possibleRange: String?): Int?` (parses `/sys/devices/system/cpu/possible` strings like `"0-7"` → `8`, `"0-3,6-7"` → `6`, `"0"` → `1`, invalid/blank → `null`)
  - Helper `private fun ltrGb(bytes: Long): String = "\u2066${modelSizeGbEn(bytes)}\u2069"` used in `summaryReasonFa` and `warningsFa`
  - `DeviceCapabilityInspector.inspect()` reads `/sys/devices/system/cpu/possible` via `parseCpuCoreCount` with fallback to `Runtime.getRuntime().availableProcessors()`, and guards `StatFs` with `runCatching` (falling back to `0L` available/total bytes on failure).

- [ ] **Step 1: Write failing tests in `GemmaModelCatalogTest.kt`**
  - Update `exactBoundariesAreEnoughForBothDiskAndRam` to verify the 10% kernel-reserve RAM tolerance:
    - For `E2B` (`recommendedRamGb = 4`): `minRam = 4 * 1_000_000_000L * 90 / 100` (`3_600_000_000L`) → `Recommended`; `minRam - 1L` → `TightRamWarning`.
    - Marketed 4 GB phone (`3_850_000_000L`) → `Recommended` for E2B; marketed 6 GB phone (`5_650_000_000L`) → `Recommended` for E4B; 3 GB phone (`2_900_000_000L`) → `TightRamWarning` for E2B.
  - Add `parseCpuCoreCount_handlesRangesListsSinglesAndInvalidInput`: `"0-7"` → `8`, `"0-3,6-7"` → `6`, `"0"` → `1`, `""` / `null` / `"bad"` → `null`.
  - Add `recommendBestModel_formatsGbValuesInEnglishLtrInSummaryAndWarnings`: assert `summaryReasonFa` (on Galaxy A15 profile: `8_052_961_280L` RAM, `105_519_587_328L` free, `arm64-v8a`, `8` cores) contains `"\u20668.05 GB\u2069"` and `"\u2066105.52 GB\u2069"` and selects `ID_GEMMA4_E4B`; assert low-disk warning contains `"\u2066"` + `"GB\u2069"`.

- [ ] **Step 2: Run `GemmaModelCatalogTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.GemmaModelCatalogTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [ ] **Step 3: Implement in `DeviceCapabilityInspector.kt`**
  - Apply `RAM_USABLE_RATIO_PERCENT = 90` in both `assessModelFit` and `assessModelFitWithPartial` (share a single `hasEnoughRam(spec, totalRamBytes)` helper).
  - Add `parseCpuCoreCount`, safe `StatFs` helper, and `ltrGb(bytes)` in `summaryReasonFa` / `warningsFa` (keep `cpuCores` and `recommendedRamGb` Persian digits where inline with Persian words).

- [ ] **Step 4: Run `GemmaModelCatalogTest` to verify pass**
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt app/src/test/java/com/rialkhan/app/domain/offline/GemmaModelCatalogTest.kt`
  - `git commit -m "fix(offline): harden RAM/CPU/StatFs detection and isolate English GB values"`

---

### Task 3: Pure JVM `DownloadSpeedMeter` and worker/ViewModel speed wiring

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt`
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt`
- Modify: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt`
- Test: `app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`
- Test: `app/src/test/java/com/rialkhan/app/ui/viewmodel/OfflineModelsViewModelWiringTest.kt`

**Interfaces:**
- Consumes: `downloadSpeedEn` (Task 1), `DownloadProgressSnapshot.speedBytesPerSecond` (Task 1).
- Produces:
  - `class DownloadSpeedMeter(initialBytes: Long = 0L, private val minWindowMs: Long = 500L, private val smoothingAlpha: Double = 0.35, private val nowMs: () -> Long = System::currentTimeMillis)` with `fun update(totalBytesOnDisk: Long): Long`
  - `ModelDownloadWorker.KEY_SPEED_BYTES_PER_SECOND = "speed_bytes_per_second"`

- [ ] **Step 1: Write failing tests**
  - In `GemmaModelRepositoryTest.kt`:
    - `speedMeter_ignoresPreExistingBytesOnResume`: start with `initialBytes = 1_000_000L` at `t = 0`; update `1_000_000L` at `t = 1000` → `0L`; update `3_000_000L` at `t = 2000` → `2_000_000L` (NOT `3_000_000L`).
    - `speedMeter_waitsForMinimumWindowAndSmoothsWithEma`: short `200 ms` update returns `0L`; first `1000 ms` sample of `1_000_000` B returns `1_000_000L`; second `1000 ms` sample of `3_000_000` B blends via `0.35 * 3_000_000 + 0.65 * 1_000_000 = 1_700_000L`.
    - `speedMeter_resetsCleanlyWhenDownloadRestartsFromZero`: after a positive speed, `update(50_000L)` (less than previous `3_000_000L`) resets baseline and returns `0L`, then next window measures from `50_000L`.
    - `sourceGuard_workerPublishesSpeedKey`: asserts `ModelDownloadWorker.kt` uses `DownloadSpeedMeter(` and `KEY_SPEED_BYTES_PER_SECOND`.
  - In `OfflineModelsViewModelWiringTest.kt`: assert `downloadSnapshotOf` reads `ModelDownloadWorker.KEY_SPEED_BYTES_PER_SECOND` and passes `speedBytesPerSecond`.

- [ ] **Step 2: Run the two test classes to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.data.offline.GemmaModelRepositoryTest" --tests "com.rialkhan.app.ui.viewmodel.OfflineModelsViewModelWiringTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [ ] **Step 3: Implement**
  - Add `DownloadSpeedMeter` in `GemmaModelRepository.kt` (do NOT change `ModelDownloadEngine.download` signature so existing 20+ test calls stay untouched).
  - In `ModelDownloadWorker.kt`: add `KEY_SPEED_BYTES_PER_SECOND`, instantiate `DownloadSpeedMeter(initialBytes = savedBytes, nowMs = SystemClock::elapsedRealtime)`, call `speedMeter.update(bytes)` inside `performDownload` callback, emit `KEY_SPEED_BYTES_PER_SECOND to speedBps` in `setProgressAsync`, and append `" (${speedText})"` in `buildNotification` when `downloadSpeedEn(speedBps) != null`.
  - In `MainViewModel.kt`: read `speedBytesPerSecond = info.progress.getLong(ModelDownloadWorker.KEY_SPEED_BYTES_PER_SECOND, 0L).coerceAtLeast(0L)` in `downloadSnapshotOf` for `ENQUEUED`/`RUNNING`/`BLOCKED` (leave `0L` for `FAILED`).

- [ ] **Step 4: Run the two test classes to verify pass**
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt app/src/test/java/com/rialkhan/app/ui/viewmodel/OfflineModelsViewModelWiringTest.kt`
  - `git commit -m "feat(offline): measure and publish live download speed via DownloadSpeedMeter"`

---

### Task 4: Settings UI — advisor title, LTR English GB values, remove gated error, show speed

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt`
- Test: `app/src/test/java/com/rialkhan/app/ui/screens/OfflineModelsUiGuardTest.kt`

**Interfaces:**
- Consumes: `modelSizeGbEn`, `downloadSpeedEn`, `DownloadProgressSnapshot.speedBytesPerSecond`.
- Produces: updated `SettingLine(label: String, value: String, ltrValue: Boolean = false)` and updated `DeviceHardwareAdvisorCard` / `OfflineModelCard` / `ModelDownloadProgress`.

- [ ] **Step 1: Update `OfflineModelsUiGuardTest.kt` (failing first)**
  - Replace `"downloadRefusalReasonFa(model.spec)"` with `!code.contains("downloadRefusalReasonFa(")` so the dead HuggingFace/checksum message can never sneak back into `SettingsScreen.kt`.
  - Add needles: `"کدام مدل آفلاین برای گوشی من مناسب است؟"`, `"modelSizeGbEn(profile.totalRamBytes)"`, `"modelSizeGbEn(profile.availableRamBytes)"`, `"modelSizeGbEn(profile.freeStorageBytes)"`, `"modelSizeGbEn(profile.totalStorageBytes)"`, `"ltrValue = true"`, `"LayoutDirection.Ltr"`, `"downloadSpeedEn(download.speedBytesPerSecond)"`.
  - Keep existing `"modelSizeGiBFa(model.spec.sizeBytes)"` and all other needles intact.

- [ ] **Step 2: Run `OfflineModelsUiGuardTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ui.screens.OfflineModelsUiGuardTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [ ] **Step 3: Implement in `SettingsScreen.kt`**
  - Add `ltrValue: Boolean = false` to `SettingLine`; when `true`, wrap the value `Text` in `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)`.
  - In `DeviceHardwareAdvisorCard`:
    - Change title to `"کدام مدل آفلاین برای گوشی من مناسب است؟"`.
    - Use `modelSizeGbEn(...)` + `ltrValue = true` for RAM total, RAM available, storage (`"${modelSizeGbEn(profile.freeStorageBytes)} / ${modelSizeGbEn(profile.totalStorageBytes)}"`), and `ltrValue = true` for `primaryAbi`.
  - In `OfflineModelCard`:
    - Keep `if (model.installed)` and `else` (for directly downloadable models) — remove the dead `downloadRefusalReasonFa(model.spec)` branch and unused import.
    - While `DownloadStatus.Running`, pass `speedText = downloadSpeedEn(download.speedBytesPerSecond)` into `ModelDownloadProgress`, rendering `speedText` in `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)` right below/beside the progress line.

- [ ] **Step 4: Run `OfflineModelsUiGuardTest` to verify pass**
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt app/src/test/java/com/rialkhan/app/ui/screens/OfflineModelsUiGuardTest.kt`
  - `git commit -m "feat(offline): refine advisor title, LTR English GB values, live speed, and drop gated UI copy"`

---

### Task 5: Glare-free Day («روز») theme and dark status/notification bar exclusion

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/ui/theme/Color.kt`
- Modify: `app/src/main/java/com/rialkhan/app/ui/theme/ThemeMode.kt`
- Modify: `app/src/main/java/com/rialkhan/app/ui/theme/Theme.kt`
- Modify: `app/src/main/java/com/rialkhan/app/MainActivity.kt`
- Test: `app/src/test/java/com/rialkhan/app/ui/theme/ThemeContractTest.kt`

**Interfaces:**
- Produces:
  - Softened glare-free Day tokens in `Color.kt`:
    - `ErgonomicLightBackground = Color(0xFFE6ECF2)`
    - `ErgonomicLightCard = Color(0xFFF6F8FA)`
    - `ErgonomicLightBorder = Color(0xFFCBD5E1)`
    - `dayTheme` default `surfaceTint = Color(0xFFDCE4ED)` and `onPrimary = Color.White` (and `onSecondary`/`onTertiary = Color.White` so saturated button labels retain crisp contrast)
  - Softened pure-white day overrides in `ThemeMode.kt` (`OBSIDIAN_GOLD`: `0xFFF2ECE0` / `0xFFF8F4EA`; `NEO_BRUTALISM`: `card = 0xFFFCF5DD`; `SWISS_MINIMAL`: `background = 0xFFE9ECEF` / `card = 0xFFF6F8FA`)
  - `RialKhanTheme` applies `SideEffect` (when `!view.isInEditMode`) setting `controller.isAppearanceLightStatusBars = false`, `controller.isAppearanceLightNavigationBars = !isDark`, and `window.statusBarColor = OledDarkBackground.toArgb()` on `Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM`
  - `MainActivity.kt` paints a dedicated dark status-bar strip (`Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(OledDarkBackground)`) above all screen content inside `RialKhanTheme`, sets `RialKhanTopBar` `windowInsets = WindowInsets(0.dp)`, and sets `Scaffold.contentWindowInsets` to `WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)` when `!imeIsVisible`.

- [ ] **Step 1: Update/add failing tests in `ThemeContractTest.kt`**
  - Update `glassMorphismDayUsesTheErgonomicTokens()` to the new glare-free tokens (`0xFFE6ECF2`, `0xFFF6F8FA`, `0xFFCBD5E1`, `0xFF0F172A`, `0xFF334155`, `0xFF0F766E`).
  - Add `dayThemesAvoidHarshPureWhiteSurfaces`: assert for every `AppThemeMode` entry that `mode.day.background != Color.White`, `mode.day.surface != Color.White`, `luminance(mode.day.background) <= 0.90f`, and `luminance(mode.day.surface) <= 0.96f`.
  - Keep `dayTextKeepsAnAvailableContrastRatio()` asserting `>= 4.5f` for all 8 skins.
  - Add source-guard test `statusBarIsExcludedFromDayThemeAndKeepsWhiteIcons`: reads `Theme.kt` and `MainActivity.kt` and verifies `isAppearanceLightStatusBars = false`, `windowInsetsTopHeight(WindowInsets.statusBars)`, `.background(OledDarkBackground)`, and `windowInsets = WindowInsets(0.dp)` inside `RialKhanTopBar`.

- [ ] **Step 2: Run `ThemeContractTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ui.theme.ThemeContractTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [ ] **Step 3: Implement in `Color.kt`, `ThemeMode.kt`, `Theme.kt`, and `MainActivity.kt`**
  - Update Day tokens in `Color.kt` and pure-white day overrides in `ThemeMode.kt`.
  - Add `SideEffect` using `WindowCompat.getInsetsController(window, view)` (resolving `Activity` via a small `tailrec fun Context.findActivity(): Activity?`) in `Theme.kt`.
  - Add top dark status-bar strip in `MainActivity.kt`'s `setContent` root inside `RialKhanTheme` (above lock/login/main app), change `RialKhanTopBar` to `windowInsets = WindowInsets(0.dp)`, and drop top inset from `Scaffold.contentWindowInsets` (`WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)`).

- [ ] **Step 4: Run full verification suite**
  - Run: `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` → Expected: `0 finding(s)`
  - Run: `.\gradlew.bat :app:testDebugUnitTest --offline --no-configuration-cache` → Expected: `BUILD SUCCESSFUL` (0 failures)
  - Run: `python tools/live_counts.py` → Expected: `rc=0` (if `MainActivity.kt`/`MainViewModel.kt`/`SettingsScreen.kt` shifts any line citation in `docs/ISSUES.md`, re-pin only those shifted numbers).

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/ui/theme/Color.kt app/src/main/java/com/rialkhan/app/ui/theme/ThemeMode.kt app/src/main/java/com/rialkhan/app/ui/theme/Theme.kt app/src/main/java/com/rialkhan/app/MainActivity.kt app/src/test/java/com/rialkhan/app/ui/theme/ThemeContractTest.kt`
  - `git commit -m "fix(theme): soften day palette and exclude status bar from light mode"`
