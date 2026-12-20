# Review fixes batch 2 — execution contract

Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder`, branch `master`, base commit `86c51ce`.

This batch applies the four review findings from the post-plan review of `703118f..86c51ce`.
Every implementer MUST read this file first and touch ONLY the files in its dispatch.
TDD: add the failing test first, run the narrow gradle command, confirm RED for the right reason,
implement minimal fix, rerun to GREEN. Controller owns git commits and final verification.

## Rules for every implementer

- Touch ONLY the files listed in your dispatch. No other file.
- Do NOT run any `git` command. Do NOT run adb/emulator/connectedAndroidTest. Do NOT dispatch subagents.
- Gradle one process at a time, always offline:
  `.\gradlew.bat :app:testDebugUnitTest --tests "<FQCN>" --offline --no-configuration-cache`
- Keep existing public signatures and existing test needles intact.
- Persian copy must obey RTL rules: never Arabic yeh (U+064A), kaf (U+0643), or teh marbuta (U+0629).
- Zero new Gradle dependencies. minSdk 24.
- Final report: exact files changed, what implemented, exact gradle command + XML
  tests/failures/errors/skipped counts, anything not done. No success claims without XML output.

## Fix 1 — DownloadSpeedMeter flicker (GemmaModelRepository.kt)

File: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt`
Test: `app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`

- In `DownloadSpeedMeter.update(totalBytesOnDisk: Long)`: replace
  `if (elapsedMs < minWindowMs) return 0L` with `if (elapsedMs < minWindowMs) return smoothedSpeed.toLong()`.
  Before the first valid window `smoothedSpeed` is `0.0`, so initial behavior is unchanged; after
  the first sample, sub-window callbacks (fast Wi-Fi reporting every 512 KB) keep the previous
  speed instead of flashing `0L`/hiding the speed text.
- Regression test in `GemmaModelRepositoryTest.kt`: after the first valid speed (`1_000_000L`),
  a following call `100ms` later (less than `minWindowMs`) still returns `1_000_000L`, not `0L`.
  Keep `speedMeter_resetsCleanlyWhenDownloadRestartsFromZero` green.

## Fix 2 — navigationBarColor on API < 35 (Theme.kt)

File: `app/src/main/java/com/rialkhan/app/ui/theme/Theme.kt`
Test: `app/src/test/java/com/rialkhan/app/ui/theme/ThemeContractTest.kt`

- Inside the same `if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM)` block that
  sets `window.statusBarColor = OledDarkBackground.toArgb()`, add:
  `window.navigationBarColor = palette.surfaceVariant.toArgb()`
  so on Android 7-14 dark navigation icons in Day mode sit on a matching light surface.
- Guard test in `ThemeContractTest.kt`: assert `Theme.kt` contains
  `window.navigationBarColor = palette.surfaceVariant.toArgb()` (in the existing
  `statusBarIsExcludedFromDayThemeAndKeepsWhiteIcons` or a new test beside it).

## Fix 3 — stale KDoc in DeviceCapabilityInspector.kt

File: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt`

- In the KDoc above `recommendBestModel`, replace the stale phrase «هیچ مدلی پنهان یا فیلتر نمی‌شود»
  with an accurate description of today's behavior: `recommendBestModel` computes advisory labels
  for all `specs`, and filtering out models that are not directly downloadable (uninstalled gated
  ones) happens in `buildOfflineModelsUi`. Change no logic.

## Fix 4 — controller-only

- Commit `.agents/teamwork/offline-ux-speed-theme/` (untracked team contract from the plan run) and
  this batch's contract.
- Verify: rtl_integrity, full debug unit tests, live_counts, git status.
