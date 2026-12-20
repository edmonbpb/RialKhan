# Offline UX, live speed & day theme — execution contract

Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder`, branch `master`.

Plan to execute: `docs/superpowers/plans/2026-12-20-offline-ux-speed-and-day-theme.md`.
Every implementer MUST read the plan file first, then its own Task section (Task N) in full.
The plan is the single source of truth; this contract only adds execution rules.

## Rules for every implementer

- Touch ONLY the files listed in your dispatch (which match your Task's Files section in the plan).
  No other file.
- Do NOT run any `git` command. Do NOT run adb/emulator/connectedAndroidTest. Do NOT dispatch subagents.
- Real TDD: write/update the failing tests first, run the narrow gradle command, confirm RED for
  the right reason, then implement minimally, rerun to GREEN.
- Gradle one process at a time, always offline:
  `.\gradlew.bat :app:testDebugUnitTest --tests "<FQCN>" --offline --no-configuration-cache`
- Keep existing public signatures and existing test needles intact unless the plan explicitly
  says to change them. Zero new Gradle dependencies.
- Persian copy must obey RTL rules: never Arabic yeh (U+064A), kaf (U+0643), or teh marbuta (U+0629).
- Task 1 must be committed before Task 2 starts because Task 2 consumes `modelSizeGbEn`.
  Task 4 consumes Task 1-3 outputs.
- Final report: exact files changed, what was implemented, exact gradle command + XML
  tests/failures/errors/skipped counts, anything not done. No success claims without the XML output.

## Task order

1. Task 1 — plan section "Task 1" (`OfflineModelUi.kt` + `OfflineModelUiTest.kt`)
2. Task 2 — plan section "Task 2" (`DeviceCapabilityInspector.kt` + `GemmaModelCatalogTest.kt`)
3. Task 3 — plan section "Task 3" (`GemmaModelRepository.kt`, `ModelDownloadWorker.kt`,
   `MainViewModel.kt` + `GemmaModelRepositoryTest.kt`, `OfflineModelsViewModelWiringTest.kt`)
4. Task 4 — plan section "Task 4" (`SettingsScreen.kt` + `OfflineModelsUiGuardTest.kt`)
5. Task 5 — plan section "Task 5" (`Color.kt`, `ThemeMode.kt`, `Theme.kt`, `MainActivity.kt` +
   `ThemeContractTest.kt`)

Controller owns: commits, cross-cutting wiring checks, full test run, `rtl_integrity.py`,
`tools/live_counts.py`, and citation re-pinning after line shifts.
