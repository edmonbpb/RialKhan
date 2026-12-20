# Gemma offline feature — review fixes contract

Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder`, branch `master`, base commit `a4ca12b`.

This contract holds the review-fix list for the Gemma resumable-download + device-advisor feature
(commits `1e36b8b..a4ca12b`). Every implementer MUST read this file first and touch ONLY the files
in its dispatch. TDD: add the failing test first, run the narrow gradle command, confirm the RED
for the right reason, implement minimal fix, rerun to GREEN.

## Rules for every implementer

- Touch ONLY the files listed in your dispatch. No other file.
- Do NOT run any `git` command. Do NOT run adb/emulator/connectedAndroidTest. Do NOT dispatch subagents.
- Gradle one process at a time:
  `.\gradlew.bat :app:testDebugUnitTest --tests "<FQCN>" --offline --no-configuration-cache`
- Keep all existing public signatures and existing test needles intact.
- Persian copy must obey RTL rules: never Arabic `ي` (U+064A), `ك` (U+0643), or `ة` (U+0629).
- minSdk = 24. Zero new gradle dependencies.
- Final report: exact files changed, what was implemented, exact gradle command + pass/fail counts,
  anything not done. No success claims without the XML/test run output.

## Fix 1 — OfflineModelUi.resolveDownloadSnapshot (Important)

File: `app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt`
Test: `app/src/test/java/com/rialkhan/app/domain/offline/OfflineModelUiTest.kt`

Bug: when `workSnapshot.status == DownloadStatus.Failed`, `resolveDownloadSnapshot` still uses
`maxOf(workSnapshot.bytesDownloaded, partialBytesOnDisk)`, so a stale WorkManager progress of
100% survives after the `.part` was discarded/removed and the card falsely shows
«ذخیره‌شده: ۱۰۰٪».

Fix: for `DownloadStatus.Failed`, `bytesDownloaded` must be `partial` only (disk truth, capped to
total), with `percent` recomputed from that; keep `maxOf(work, partial)` for `Running`. Preserve
`errorFa` and `status`. If total is 0, percent falls back to 0 (not workSnapshot.percent) for Failed.

Tests to add:
- Failed with `workSnapshot` `bytesDownloaded=1_000L, percent=100, totalBytes=1_000L` and
  `partialBytesOnDisk=0L`, `totalSizeBytes=1_000L` -> `bytesDownloaded == 0L`, `percent == 0`,
  `status == Failed`, `running == false`, `errorFa` preserved.
- Failed with work `bytesDownloaded=0L, percent=0, totalBytes=1_000L` and `partialBytesOnDisk=250L`,
  `totalSizeBytes=1_000L` -> `bytesDownloaded == 250L`, `percent == 25`, `status == Failed`.
- Existing Running and Paused tests must stay green.

## Fix 2 — GemmaModelRepository (Medium-high)

File: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt`
Test: `app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`

2a. Early TCP EOF: the `written < size || !part.isFile` throw of
`ModelDownloadException(INCOMPLETE_DOWNLOAD_FA)` in `ModelDownloadEngine.download` must pass
`retryable = true` so the worker retries and resumes from `.part`. Keep the `metaMismatch` +
`cleanRestartUsed` throw (`storage.discardPart(id); if (cleanRestartUsed) throw
ModelDownloadException(INCOMPLETE_DOWNLOAD_FA)`) at `retryable = false` (the default).

2b. In `download`, when calling `storage.savePartMeta(...)` on an append (`response.append &&
offset > 0L`), fill missing response metadata from `existingMeta`:
`etag = response.etag ?: existingMeta?.etag`,
`lastModified = response.lastModified ?: existingMeta?.lastModified`,
`totalBytes = response.totalBytes ?: existingMeta?.totalBytes`.
For a fresh/non-append download keep existing behavior (response values only). Note: when the
server ignores Range (`!append && offset > 0L`), `discardPart` runs and offset resets to 0, so
`existingMeta` must be re-read or treated as null for the fresh save (do not resurrect stale meta
after discarding the part; capture `existingMeta` before the `if (!append && offset > 0L)` block or
set it to null when discarding).

2c. In `GemmaModelRepository.requestDownload(modelId)`, if raw
`partialBytes(modelId) > modelSpec.sizeBytes` treat the corrupt `.part` as `0L` for the free-space
preflight (engine discards it and restarts from zero), i.e. compute something equivalent to:
`val rawPartial = partialBytes(modelId); val partial = if (rawPartial > modelSpec.sizeBytes) 0L else rawPartial; val remaining = (modelSpec.sizeBytes - partial).coerceAtLeast(0L)`.

Tests to add (JVM, ModelDownloadEngine is pure):
- Early EOF: source returns fewer bytes than spec size on a fresh call (no exception thrown,
  just truncated stream) -> `ModelDownloadException` with `retryable == true` and `.part` retained.
- Metadata merge: existing `.part` + `.part.meta` with etag/lastModified/totalBytes, resume
  response omits etag & lastModified (`etag = null`, `lastModified = null`) but totalBytes matches ->
  after download completes, verify via a second interrupted download or by capturing meta? Simplest
  observable: resume with response having `etag = null, lastModified = null` and existing meta
  etag `"v1"` must NOT count as a mismatch (it already doesn't), and after a first response that
  omits etag/lastModified mid-stream interruption the saved meta must still hold existing values.
  Implement test by: write `.part` (200 of 1000 bytes) + meta(etag="v1", lastModified="Mon, ...",
  totalBytes=1000); source returns append response of only 100 bytes with
  `etag=null, lastModified=null, totalBytes=1000` -> engine throws retryable INCOMPLETE; then
  `storage.readPartMeta(id)` must equal the merged metadata (`etag="v1"`, same lastModified,
  totalBytes=1000). Also a fresh download response with etag `"v2"` saves `"v2"` normally.
- Preflight corrupt `.part`: source-guard test on `GemmaModelRepository.kt` (requestDownload is
  coupled to Context/WorkManager, so assert the body contains the > sizeBytes guard treating raw
  partial as `0L`, e.g. check the `requestDownload` body has `> modelSpec.sizeBytes` and `0L`,
  and `partialBytes(modelId)`). Keep it specific to the `requestDownload` function body.

## Fix 3 — MainViewModel wiring (Medium)

File: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt`
Test: `app/src/test/java/com/rialkhan/app/ui/viewmodel/OfflineModelsViewModelWiringTest.kt`

Bug: `offlineModels` combine does not include `deviceHardwareProfile` (it only reacts via the
refresh counter and reads `_deviceHardwareProfile.value` inside the snapshot), and `.part` bytes
are re-read separately. Fix:
- Wire `deviceHardwareProfile` into the `offlineModels` combine (4 sources: `_preferences`,
  `_offlineModelsRefresh`, `combine(modelDownloadFlows)`, `deviceHardwareProfile`).
- Pass the received `profile` into `offlineModelsSnapshot(prefs, works, profile)` instead of
  reading `_deviceHardwareProfile.value` inside the snapshot function.
- Compute `partialBytesByModelId()` once per `offlineModelsSnapshot` emission and reuse it for
  both `DeviceCapabilityRules.recommendBestModel(...)` and `resolveDownloadSnapshot(...)`
  (already the case inside the snapshot; keep it and remove the `_deviceHardwareProfile.value`
  read from the snapshot).
- Keep `modelRecommendation` working as is (it may still combine deviceHardwareProfile +
  _offlineModelsRefresh); keep `refreshDeviceCapability()` refreshing both.
- Update the initial `offlineModels` stateIn value to pass `_deviceHardwareProfile.value`.

Tests to add in `OfflineModelsViewModelWiringTest.kt`:
- `offlineModels` combine includes `deviceHardwareProfile` (the `val offlineModels: StateFlow<...>`
  initializer block contains `deviceHardwareProfile`), and the snapshot is called with `profile`.
- The `offlineModelsSnapshot` body no longer reads `_deviceHardwareProfile.value` (assert
  `!snapshot.contains("_deviceHardwareProfile.value")`) and still calls `partialBytes` at most
  once in the body? Prefer: `snapshot.contains("partialBytes")` once — assert count of
  `localGemmaRepository.partialBytes(` within the snapshot body == 0 (helper call) and the helper
  is called once; simpler deterministic assertions: snapshot contains `profile:` parameter and
  `recommendBestModel(` with `profile = profile`, and does not contain `_deviceHardwareProfile.value`.
  Keep existing tests passing (note one existing test asserts file-level `localGemmaRepository.partialBytes(`).

## Fix 4 — SettingsScreen buttons wrap (Minor-medium)

File: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt`
Test: `app/src/test/java/com/rialkhan/app/ui/screens/OfflineModelsUiGuardTest.kt`

Bug: the Running state pause/cancel buttons Row and `SavedDownloadActions` Row squeeze on narrow
screens / large font scale. Replace those two rows with `FlowRow` (import
`androidx.compose.foundation.layout.ExperimentalLayoutApi` and `FlowRow`; annotate the affected
composables with `@OptIn(ExperimentalLayoutApi::class)`). Keep existing needles intact, including
`viewModel.pauseModelDownload(model.spec.id)` etc.

Test to add in `OfflineModelsUiGuardTest.kt`: source guard asserting SettingsScreen.kt contains
`FlowRow(` and `ExperimentalLayoutApi`, and that the `SavedDownloadActions` body uses `FlowRow(`.

## Fix 5 — DeviceCapabilityRules corrupt `.part` guard (Minor)

File: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt`
Test: `app/src/test/java/com/rialkhan/app/domain/offline/GemmaModelCatalogTest.kt`

Bug: `hasEnoughStorageToResume` subtracts `partialBytes` even when `partialBytes >
spec.sizeBytes`; a corrupt oversized `.part` is discarded by the engine and re-downloaded from
zero, so the preflight must treat `partialBytes > spec.sizeBytes` as `0L`.

Fix: in `hasEnoughStorageToResume`, compute
`val effectivePartial = if (partialBytes > spec.sizeBytes) 0L else partialBytes.coerceAtLeast(0L)`
then `remaining = (spec.sizeBytes - effectivePartial).coerceAtLeast(0L)`.

Test to add: for E2B (`spec.sizeBytes`), `partialBytes = spec.sizeBytes + 10L`,
`freeStorageBytes = STORAGE_HEADROOM_BYTES + 10L` (less than full model) ->
`hasEnoughStorageToResume == false` and `assessModelFitWithPartial == InsufficientDiskSpace`;
while with a valid partial (`sizeBytes - 100L`) the same free storage would pass (or simply assert
the oversized case equals the partial=0 behavior).
