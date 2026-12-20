# Gemma Resumable Download Manager & Smart Device Advisor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add true pause/resume downloading (preserving partial bytes safely across pauses, network drops, and app restarts) and a smart hardware/storage advisor that inspects the phone and recommends the most suitable Gemma offline model.

**Architecture:** Extend the existing offline pipeline (`GemmaModelStorage`, `ModelDownloadEngine`, `ModelDownloadWorker`, `DeviceCapabilityRules`, `DeviceCapabilityInspector`, `OfflineModelUi`, `MainViewModel`, `SettingsScreen`) without adding dependencies or duplicating classes. Pure JVM logic owns range/metadata integrity, retry classification, resume-aware disk checks, and model recommendations; Android classes only read `ActivityManager`/`StatFs`/`Build` and run `WorkManager`.

**Tech Stack:** Kotlin, Android Jetpack Compose, WorkManager (`CoroutineWorker`), OkHttp, JUnit 4 (JVM-pure unit tests).

**Spec:** Owner request in chat (2026-12-20): add (1) a download manager with resume that keeps already-downloaded bytes on disk, and (2) a smart hardware/memory inspector that shows which Gemma model suits the user's phone.

## Global Constraints

- `minSdk = 24` — do not use `java.nio.file.Files` or API 26+ file APIs without SDK guards.
- Open catalog rule: all four entries in `GemmaModelCatalog.ALL` remain visible; recommendations and warnings are purely soft/advisory and never hide, filter, or lock any model.
- Never invent SHA-256 checksums or enable direct download for gated Gemma 3n models (`requiresHuggingFaceAccess = true`, `sha256 = ""`).
- Keep all existing public signatures, `WorkManager` `KEY_*` constants, `ExistingWorkPolicy.KEEP`, and source-guard needles intact (`GemmaModelCatalogTest`, `GemmaModelRepositoryTest`, `OfflineModelUiTest`, `OfflineModelsViewModelWiringTest`, `OfflineModelsUiGuardTest`).
- Persian copy must obey RTL rules: never use Arabic `ي` (U+064A), `ك` (U+0643), or `ة` (U+0629); run `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` and confirm `0 finding(s)`.
- Reuse `modelSizeGiBFa` and `PersianNumberUtil.toPersianDisplay` (decimal separator `\u066B`, Latin `GB` suffix) for sizes shown in the UI.
- Zero new Gradle dependencies.

## Review Focus

1. **Remote file revision changed mid-download** (different `ETag`, `Last-Modified`, or `Content-Range` total ≠ `spec.sizeBytes`): must discard stale `.part` and `.part.meta`, reset to byte `0`, and re-download cleanly instead of appending mismatched bytes.
2. **Resuming when remaining bytes fit on disk but full model size does not**: storage checks must subtract `partialBytes` before comparing against `freeStorageBytes` so resuming an almost-finished model is not blocked or falsely warned.
3. **Server returns HTTP `416 Range Not Satisfiable` or `200 OK` when `offset > 0`**: `200 OK` must truncate `.part` and report `0` progress before rewriting; `416` with `offset > 0` must discard `.part`/`.part.meta` and fail/restart cleanly instead of looping forever.
4. **App restarted or WorkManager queue empty with `.part > 0` already on disk**: UI must surface `DownloadStatus.Paused` with exact saved bytes/percent, «ادامه دانلود», and «پاک‌کردن فایل ناقص», never a plain «دانلود» button that hides saved progress.
5. **Non-`arm64-v8a` ABI, critically low free RAM (`isLowMemory` or very low `availMem`), or insufficient storage for every directly downloadable model**: `recommendBestModel` must return `recommendedModelId = null` with a concrete Persian explanation and warnings rather than recommending an unusable model.

---

## File Structure

- Modify: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt` — `.part.meta` sidecar, `ETag`/`Last-Modified`/`Content-Range` validation, retryable error classification, `416` handling, `partialBytes()`, `pauseDownload()`, and resume-aware free-space preflight.
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt` — exponential backoff + bounded `Result.retry()` for transient errors while keeping `.part`, and initial progress emission from `partialBytes` when resuming.
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt` — `DeviceHardwareProfile`, `ModelRecommendation`, `hasEnoughStorageToResume`, `assessModelFitWithPartial`, `recommendBestModel`, and `DeviceCapabilityInspector.inspect()`.
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt` — `DownloadStatus`, `isRecommended`, `resolveDownloadSnapshot`, and optional `recommendedModelId` parameter on `buildOfflineModelsUi`.
- Modify: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` — `deviceHardwareProfile`, `modelRecommendation`, `refreshDeviceCapability()`, `pauseModelDownload()`, and resume-aware `offlineModelsSnapshot`.
- Modify: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt` — `DeviceHardwareAdvisorCard` and pause/resume/discard controls on `OfflineModelCard`.
- Tests: extend `GemmaModelRepositoryTest.kt`, `GemmaModelCatalogTest.kt`, `OfflineModelUiTest.kt`, `OfflineModelsViewModelWiringTest.kt`, and `OfflineModelsUiGuardTest.kt`.

---

### Task 1: Resumable download metadata, range-mismatch recovery, and retry classification

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt`
- Test: `app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`

**Interfaces:**
- Consumes: existing `GemmaModelStorage`, `DownloadResponse`, `DownloadSource`, `OkHttpDownloadSource`, `ModelDownloadEngine`.
- Produces:
  - `data class PartMetadata(val etag: String? = null, val lastModified: String? = null, val totalBytes: Long? = null)`
  - `GemmaModelStorage.partMetaFile(id: String): File`, `readPartMeta(id: String): PartMetadata?`, `savePartMeta(id: String, meta: PartMetadata)` (`discardPart` and `promote` also delete the meta file)
  - `DownloadResponse` adds defaulted `val etag: String? = null`, `val lastModified: String? = null`, `val statusCode: Int = if (append) 206 else 200`
  - `open class ModelDownloadException(message: String, cause: Throwable? = null, val retryable: Boolean = false) : IOException(message, cause)`
  - `fun isRetryableDownloadFailure(error: Throwable): Boolean`

- [x] **Step 1: Write failing tests in `GemmaModelRepositoryTest.kt`**
  - `partMetadata_savesReadsAndClearsOnDiscardOrPromote`: verifies round-trip of `etag`, `lastModified`, `totalBytes` (including `null` fields), and deletion on `discardPart` and `promote`.
  - `resumeWithChangedEtagOrLastModified_discardsStalePartAndRedownloadsFromZero`: seeds `.part` + `.part.meta` with `"v1"`, returns `206` with `"v2"` on first call and `200` full body with `"v2"` on second call; asserts first call requested `offset`, second call requested `0L`, final file equals new bytes, and `.part.meta` is deleted after `promote`.
  - `resumeWithMismatchedContentRangeTotal_discardsStalePartAndRedownloadsFromZero`: seeds `.part` with `spec.sizeBytes` mismatch in `totalBytes`; asserts engine discards `.part`, re-opens at `0L`, and completes with valid SHA-256.
  - `serverReturning416OnResume_discardsStalePartAndThrowsRetryable`: returns HTTP `416` from `OkHttpDownloadSource` when `rangeStart > 0`; asserts `ModelDownloadException` with `retryable == true` and `.part`/`.part.meta` discarded in engine.
  - `serverIgnoringRange_reportsZeroResetBeforeFullRewrite`: asserts progress resets to `0` (or starts fresh from the new response) when server returns `200` for `offset > 0`.
  - `isRetryableDownloadFailure_classifiesTransientVsPermanentErrors`: `IOException` (non-`ModelDownloadException`), HTTP `429`/`500`/`503` -> `true`; HTTP `401`/`403`/`404`/`410`, checksum mismatch, gated refusal, exceeded size -> `false`.

- [x] **Step 2: Run the tests to verify they fail**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.data.offline.GemmaModelRepositoryTest" --offline --no-configuration-cache`
  - Expected: FAIL (unresolved `PartMetadata`, `isRetryableDownloadFailure`, etc.).

- [x] **Step 3: Implement in `GemmaModelRepository.kt`**
  - Store `PartMetadata` as a 3-line UTF-8 text file `<id>.litertlm.part.meta` (no new JSON dependency): line 1 `etag`, line 2 `lastModified`, line 3 `totalBytes`.
  - In `OkHttpDownloadSource.open`: capture `ETag` and `Last-Modified` headers; classify HTTP `416` explicitly as `ModelDownloadException(..., retryable = true)` and `429` / `500..599` as `retryable = true`; `401`/`403`/`404`/`410` and other 4xx as `retryable = false`.
  - In `ModelDownloadEngine.download`:
    - Check `isMetadataCompatible(existingMeta, response, spec.sizeBytes)` when `response.append && offset > 0L`. A mismatch occurs if `response.totalBytes != null && response.totalBytes != spec.sizeBytes`, or if both `existingMeta?.etag` and `response.etag` are non-blank and differ, or if both `existingMeta?.lastModified` and `response.lastModified` are non-blank and differ.
    - On mismatch or `416` while `offset > 0L`, discard `.part` and `.part.meta`, set `offset = 0L`, and perform one clean restart from `0L` (if it fails again, throw).
    - When `response.append == false && offset > 0L`, truncate `.part`, clear stale meta, report `(0L, size, 0)`, and write from `0L`.
    - Save fresh `PartMetadata` right after opening a valid stream; delete it in `discardPart` and `promote`.
    - `isRetryableDownloadFailure(error)`: returns `error.retryable` for `ModelDownloadException`, `false` for `CancellationException`, `true` for other `IOException`.
    - Keep `CancellationException` path preserving `.part` and `.part.meta`.

- [x] **Step 4: Run `GemmaModelRepositoryTest` to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.data.offline.GemmaModelRepositoryTest" --offline --no-configuration-cache`
  - Expected: PASS (all existing + new cases green).

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`
  - `git commit -m "feat(offline): validate resume metadata and classify retryable errors"`

---

### Task 2: Non-destructive pause, resume-aware disk preflight, and WorkManager auto-retry

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt`
- Modify: `app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt`
- Test: `app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`

**Interfaces:**
- Consumes: `isRetryableDownloadFailure` (Task 1), `DeviceCapabilityRules.hasEnoughStorageToResume` (wait: keep Task 2 independent of Task 3 by computing remaining space check inline against `DeviceCapabilityRules.STORAGE_HEADROOM_BYTES` or ordering Task 3 before Task 2? Use `DeviceCapabilityRules.STORAGE_HEADROOM_BYTES` directly in Task 2, then reuse `hasEnoughStorageToResume` in Task 3 — or simply place **Task 3's pure rule first**; to avoid back-references, keep the helper inline in Task 2 using the existing `DeviceCapabilityRules.STORAGE_HEADROOM_BYTES` constant, zero forward dependency!).
- Produces:
  - `GemmaModelRepository.partialBytes(modelId: String): Long`
  - `GemmaModelRepository.pauseDownload(modelId: String)` (cancels WorkManager job, **keeps** `.part` and `.part.meta`)
  - `GemmaModelRepository.cancelDownload(modelId: String)` (unchanged contract: cancels WorkManager job **and** discards `.part` and `.part.meta`)
  - `GemmaModelRepository.requestDownload(modelId: String): DownloadRequestOutcome` (adds resume-aware free-space preflight using an injectable `freeStorageBytesProvider: () -> Long` defaulted to `StatFs(appContext.filesDir.absolutePath).availableBytes`)
  - `ModelDownloadWorker.MAX_RETRY_ATTEMPTS = 3` and `retryDecisionOf(error: Throwable, runAttemptCount: Int): Boolean`

- [x] **Step 1: Write failing tests in `GemmaModelRepositoryTest.kt`**
  - `retryDecisionOf_retriesOnlyTransientErrorsBelowAttemptCap`: `IOException` with attempts `0, 1, 2` -> `true`; with attempt `3` -> `false`; non-retryable `ModelDownloadException` with attempt `0` -> `false`; `CancellationException` -> `false`.
  - `sourceGuard_pauseDownloadKeepsPartWhileCancelDownloadDiscardsPart`: slices `fun pauseDownload(` and `fun cancelDownload(` in `GemmaModelRepository.kt`; asserts `pauseDownload` calls `ModelDownloadWorker.cancel(` and does **not** call `discardPart(`, while `cancelDownload` calls both.
  - `sourceGuard_workerUsesBackoffAndRetainedPartialProgress`: verifies `ModelDownloadWorker.kt` calls `setBackoffCriteria(`, `Result.retry()`, `retryDecisionOf(`, and reports `repository.partialBytes(modelId)` before starting `performDownload`.

- [x] **Step 2: Run `GemmaModelRepositoryTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.data.offline.GemmaModelRepositoryTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [x] **Step 3: Implement in `GemmaModelRepository.kt` and `ModelDownloadWorker.kt`**
  - In `GemmaModelRepository`:
    - Add optional constructor param `private val freeStorageBytesProvider: () -> Long = { StatFs(context.applicationContext.filesDir.absolutePath).availableBytes }`.
    - In `requestDownload(modelId)`: after refusal & installed checks, compute `remaining = (spec.sizeBytes - storage.partialBytes(modelId)).coerceAtLeast(0L)` and `required = remaining + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES`. If `freeStorageBytesProvider() < required`, return `DownloadRequestOutcome.Refused` with a Persian message naming the required free GiB via `modelSizeGiBFa(required)`.
    - Add `partialBytes(modelId)` and `pauseDownload(modelId)`.
  - In `ModelDownloadWorker`:
    - Define `const val MAX_RETRY_ATTEMPTS = 3` and top-level pure `internal fun retryDecisionOf(error: Throwable, runAttemptCount: Int): Boolean`.
    - On start of `doWork()`, emit initial progress with `repository.partialBytes(modelId)` and `model.sizeBytes` so resuming shows saved progress right away.
    - In `catch (e: Exception)`: return `Result.retry()` when `retryDecisionOf(e, runAttemptCount)` is `true`, otherwise `Result.failure(workDataOf(KEY_ERROR_FA to message))`.
    - In `enqueue`: add `.setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)`.

- [x] **Step 4: Run tests to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.data.offline.GemmaModelRepositoryTest" --offline --no-configuration-cache`
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/data/offline/GemmaModelRepository.kt app/src/main/java/com/rialkhan/app/data/offline/ModelDownloadWorker.kt app/src/test/java/com/rialkhan/app/data/offline/GemmaModelRepositoryTest.kt`
  - `git commit -m "feat(offline): add non-destructive pause, space preflight, and worker retry"`

---

### Task 3: Smart device hardware profiler and model recommendation rules

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt`
- Test: `app/src/test/java/com/rialkhan/app/domain/offline/GemmaModelCatalogTest.kt`

**Interfaces:**
- Consumes: `GemmaModelSpec`, `GemmaModelCatalog`, `DeviceAdvisory`, `DeviceCapabilityRules.STORAGE_HEADROOM_BYTES`, `modelSizeGiBFa`.
- Produces:
  - `data class DeviceHardwareProfile(val totalRamBytes: Long, val availableRamBytes: Long, val isLowMemory: Boolean, val freeStorageBytes: Long, val totalStorageBytes: Long, val cpuCores: Int, val supportedAbis: List<String>, val androidSdkInt: Int)` with `val supportsArm64: Boolean get() = "arm64-v8a" in supportedAbis` and `val primaryAbi: String get() = supportedAbis.firstOrNull().orEmpty()`
  - `data class ModelRecommendation(val recommendedModelId: String?, val perModelAdvisory: Map<String, DeviceAdvisory>, val summaryReasonFa: String, val warningsFa: List<String>)`
  - `DeviceCapabilityRules.hasEnoughStorageToResume(spec: GemmaModelSpec, partialBytes: Long, freeStorageBytes: Long): Boolean`
  - `DeviceCapabilityRules.assessModelFitWithPartial(spec: GemmaModelSpec, totalRamBytes: Long, freeStorageBytes: Long, partialBytes: Long): DeviceAdvisory`
  - `DeviceCapabilityRules.recommendBestModel(specs: List<GemmaModelSpec>, profile: DeviceHardwareProfile, partialBytesByModelId: Map<String, Long> = emptyMap()): ModelRecommendation`
  - `DeviceCapabilityInspector.inspect(): DeviceHardwareProfile`

- [x] **Step 1: Write failing tests in `GemmaModelCatalogTest.kt`**
  - `resumeStorageCheckSubtractsAlreadyDownloadedBytes`: `spec = E2B` (`2.48 GB`), `partialBytes = 2.0 GB`, `freeStorageBytes = 1.2 GB` -> `hasEnoughStorageToResume == true` and `assessModelFitWithPartial == Recommended`, while `partialBytes = 0` gives `InsufficientDiskSpace`.
  - `recommendBestModel_highEndPhonePrefersGemma4E4B`: 8 GB total RAM, 5 GB avail RAM, 20 GB free storage, `arm64-v8a`, 8 cores -> `recommendedModelId == ID_GEMMA4_E4B`, empty warnings, non-blank Persian summary mentioning `Gemma 4 E4B`.
  - `recommendBestModel_midRangePhonePrefersGemma4E2B`: 4 GB total RAM, 2 GB avail RAM, 10 GB free storage, `arm64-v8a`, 8 cores -> `recommendedModelId == ID_GEMMA4_E2B` (never recommends gated Gemma 3n models!).
  - `recommendBestModel_lowRamOrInsufficientDiskReturnsNullHonestly`: (a) 2 GB total RAM with 10 GB free -> `recommendedModelId == null`, warning about RAM; (b) 8 GB total RAM with 1 GB free -> `recommendedModelId == null`, warning with required storage shortfall; (c) never recommends a model whose `isDirectlyDownloadable == false`.
  - `recommendBestModel_nonArm64AbiWarnsAndDoesNotRecommend`: `supportedAbis = listOf("armeabi-v7a")` -> `recommendedModelId == null` and `warningsFa` contains a clear `arm64-v8a` compatibility warning.
  - `recommendBestModel_lowAvailableRamAddsSoftWarningWithoutHidingModels`: 8 GB total RAM, `availMem = 800 MB`, `isLowMemory = true`, 20 GB free -> `warningsFa` warns that currently free RAM is low; `perModelAdvisory.size == specs.size`.

- [x] **Step 2: Run `GemmaModelCatalogTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.GemmaModelCatalogTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [x] **Step 3: Implement in `DeviceCapabilityInspector.kt`**
  - Keep existing `DeviceAdvisory`, `STORAGE_HEADROOM_BYTES`, and `assessModelFit(spec, totalRamBytes, freeStorageBytes)` unchanged.
  - `hasEnoughStorageToResume`: `(spec.sizeBytes - partialBytes.coerceAtLeast(0L)).coerceAtLeast(0L) + STORAGE_HEADROOM_BYTES <= freeStorageBytes`.
  - `assessModelFitWithPartial`: same priority as `assessModelFit`, using `hasEnoughStorageToResume` for the disk branch.
  - `recommendBestModel`:
    - Build `perModelAdvisory` for **all** `specs` using `assessModelFitWithPartial`.
    - Add soft warning if `profile.isLowMemory || profile.availableRamBytes in 1 until 1_500_000_000L`.
    - If `!profile.supportsArm64`: add `arm64-v8a` warning, return `recommendedModelId = null`.
    - Filter candidates to `spec.isDirectlyDownloadable && perModelAdvisory[spec.id] == DeviceAdvisory.Recommended`.
    - If non-empty: pick the strongest candidate (highest `recommendedRamGb`, tie-break highest `sizeBytes`), explain in Persian using measured RAM GiB, free storage GiB, and ABI.
    - If empty: explain in Persian why none fits cleanly (distinguishing disk vs RAM shortfall) and add concrete warnings.
  - In `DeviceCapabilityInspector.inspect()`: read `ActivityManager.MemoryInfo` (`totalMem`, `availMem`, `lowMemory`), `StatFs(context.filesDir.absolutePath)` (`availableBytes`, `totalBytes`), `Runtime.getRuntime().availableProcessors()`, `Build.SUPPORTED_ABIS.toList()`, `Build.VERSION.SDK_INT`.

- [x] **Step 4: Run `GemmaModelCatalogTest` to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.GemmaModelCatalogTest" --offline --no-configuration-cache`
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/domain/offline/DeviceCapabilityInspector.kt app/src/test/java/com/rialkhan/app/domain/offline/GemmaModelCatalogTest.kt`
  - `git commit -m "feat(offline): add hardware profiler and smart Gemma model recommendation"`

---

### Task 4: Paused/resumable download snapshot and recommendation UI model

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt`
- Test: `app/src/test/java/com/rialkhan/app/domain/offline/OfflineModelUiTest.kt`

**Interfaces:**
- Consumes: `GemmaModelSpec`, `DeviceAdvisory`.
- Produces:
  - `enum class DownloadStatus { Running, Paused, Failed }`
  - `DownloadProgressSnapshot` gains defaulted `val status: DownloadStatus = when { running -> DownloadStatus.Running; errorFa != null -> DownloadStatus.Failed; else -> DownloadStatus.Paused }`
  - `OfflineModelUi` gains defaulted `val isRecommended: Boolean = false`
  - `buildOfflineModelsUi(..., recommendedModelId: String? = null)` (defaulted so all existing callers stay valid)
  - `fun resolveDownloadSnapshot(workSnapshot: DownloadProgressSnapshot?, partialBytesOnDisk: Long, totalSizeBytes: Long): DownloadProgressSnapshot?`

- [x] **Step 1: Write failing tests in `OfflineModelUiTest.kt`**
  - `resolveDownloadSnapshot_reportsPausedProgressFromDiskWhenNoActiveWork`: `workSnapshot = null`, `partialBytesOnDisk = 1_000_000_000L`, `totalSizeBytes = 2_000_000_000L` -> `status == Paused`, `running == false`, `percent == 50`, `bytesDownloaded == 1_000_000_000L`, `errorFa == null`.
  - `resolveDownloadSnapshot_keepsRunningAndUsesMaxOfWorkAndDiskBytes`: `workSnapshot = Running(percent = 10, bytes = 200L)`, `partialBytesOnDisk = 500L`, `totalSizeBytes = 1_000L` -> `status == Running`, `bytesDownloaded == 500L`, `percent == 50`.
  - `resolveDownloadSnapshot_keepsFailedErrorAndSavedBytes`: `workSnapshot = Failed(percent = 0, errorFa = "خطا")`, `partialBytesOnDisk = 250L`, `totalSizeBytes = 1_000L` -> `status == Failed`, `errorFa == "خطا"`, `bytesDownloaded == 250L`, `percent == 25`.
  - `resolveDownloadSnapshot_returnsNullWhenIdleAndNoPartialBytes`: `workSnapshot = null`, `partialBytesOnDisk = 0L` -> `null`.
  - `buildOfflineModelsUi_marksOnlyRecommendedNotInstalledModel`: verifies `isRecommended == true` only for `recommendedModelId`, and `false` for all others (and still keeps all 4 models visible).

- [x] **Step 2: Run `OfflineModelUiTest` to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.OfflineModelUiTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [x] **Step 3: Implement in `OfflineModelUi.kt`**
  - Add `DownloadStatus`, default `status` on `DownloadProgressSnapshot`, default `isRecommended` on `OfflineModelUi`, defaulted `recommendedModelId` on `buildOfflineModelsUi`, and `resolveDownloadSnapshot`.

- [x] **Step 4: Run `OfflineModelUiTest` to verify pass**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.domain.offline.OfflineModelUiTest" --offline --no-configuration-cache`
  - Expected: PASS.

- [ ] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/domain/offline/OfflineModelUi.kt app/src/test/java/com/rialkhan/app/domain/offline/OfflineModelUiTest.kt`
  - `git commit -m "feat(offline): expose paused download progress and recommended flag in UI model"`

---

### Task 5: ViewModel wiring, Settings advisor card, pause/resume controls, and final verification

**Files:**
- Modify: `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt`
- Modify: `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt`
- Test: `app/src/test/java/com/rialkhan/app/ui/viewmodel/OfflineModelsViewModelWiringTest.kt`
- Test: `app/src/test/java/com/rialkhan/app/ui/screens/OfflineModelsUiGuardTest.kt`

**Interfaces:**
- Consumes: `localGemmaRepository.partialBytes`, `localGemmaRepository.pauseDownload`, `localGemmaRepository.cancelDownload`, `deviceCapabilityInspector.inspect()`, `DeviceCapabilityRules.recommendBestModel`, `resolveDownloadSnapshot`, `DownloadStatus`.
- Produces:
  - `MainViewModel.deviceHardwareProfile: StateFlow<DeviceHardwareProfile>`
  - `MainViewModel.modelRecommendation: StateFlow<ModelRecommendation>`
  - `MainViewModel.refreshDeviceCapability()`
  - `MainViewModel.pauseModelDownload(modelId: String)`
  - `DeviceHardwareAdvisorCard` composable in `SettingsScreen.kt`

- [x] **Step 1: Add failing source-guard tests**
  - In `OfflineModelsViewModelWiringTest.kt`: assert `MainViewModel.kt` exposes `val deviceHardwareProfile: StateFlow<DeviceHardwareProfile>`, `val modelRecommendation: StateFlow<ModelRecommendation>`, `fun refreshDeviceCapability()`, `fun pauseModelDownload(`, delegates `pauseModelDownload` to `localGemmaRepository.pauseDownload(modelId)`, calls `deviceCapabilityInspector.inspect()`, `DeviceCapabilityRules.recommendBestModel(`, `resolveDownloadSnapshot(`, and `localGemmaRepository.partialBytes(`.
  - In `OfflineModelsUiGuardTest.kt`: assert `SettingsScreen.kt` contains `DeviceHardwareAdvisorCard(`, `viewModel.deviceHardwareProfile`, `viewModel.modelRecommendation`, `viewModel.refreshDeviceCapability()`, `viewModel.pauseModelDownload(model.spec.id)`, `DownloadStatus.Paused`, `"توقف موقت"`, `"ادامه دانلود"`, `"پاک‌کردن فایل ناقص"`, `"پیشنهاد‌شده برای گوشی شما"`, and `"بررسی مجدد سخت‌افزار"`.

- [x] **Step 2: Run the two guard tests to verify failure**
  - Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ui.viewmodel.OfflineModelsViewModelWiringTest" --tests "com.rialkhan.app.ui.screens.OfflineModelsUiGuardTest" --offline --no-configuration-cache`
  - Expected: FAIL.

- [x] **Step 3: Implement wiring in `MainViewModel.kt` and UI in `SettingsScreen.kt`**
  - In `MainViewModel.kt`:
    - Add `_deviceHardwareProfile = MutableStateFlow(deviceCapabilityInspector.inspect())`, expose `deviceHardwareProfile`.
    - Add `refreshDeviceCapability()` that updates `_deviceHardwareProfile.value = deviceCapabilityInspector.inspect()` and increments `_offlineModelsRefresh`.
    - Compute `modelRecommendation: StateFlow<ModelRecommendation>` via `combine(deviceHardwareProfile, _offlineModelsRefresh)` passing `partialBytesById`.
    - In `offlineModelsSnapshot`: compute `partialBytesById`, `recommendation = DeviceCapabilityRules.recommendBestModel(...)`, resolve each download via `resolveDownloadSnapshot(workSnapshot, partialBytesById[spec.id] ?: 0L, spec.sizeBytes)`, and pass `advisories = recommendation.perModelAdvisory`, `recommendedModelId = recommendation.recommendedModelId` to `buildOfflineModelsUi`.
    - Add `pauseModelDownload(modelId)` delegating to `localGemmaRepository.pauseDownload(modelId)` and incrementing `_offlineModelsRefresh`.
    - Keep `cancelModelDownload(modelId)` delegating to `localGemmaRepository.cancelDownload(modelId)` (destructive cancel/discard).
  - In `SettingsScreen.kt`:
    - Collect `deviceProfile` and `recommendation`, render `DeviceHardwareAdvisorCard` inside the `"مدل‌های آفلاین (Gemma)"` card right above `offlineModels.forEach`: show total/available RAM, free/total storage, CPU cores, `primaryAbi`, `summaryReasonFa`, any `warningsFa`, and a `"بررسی مجدد سخت‌افزار"` button.
    - In `OfflineModelCard`:
      - Show `"پیشنهاد‌شده برای گوشی شما"` badge when `model.isRecommended`.
      - `DownloadStatus.Running`: show `LinearProgressIndicator`, byte progress (`modelSizeGiBFa(download.bytesDownloaded)` از `modelSizeGiBFa(model.spec.sizeBytes)` + percent), `"توقف موقت"` (`pauseModelDownload`), and `"لغو و پاک‌کردن"` (`cancelModelDownload`).
      - `DownloadStatus.Paused` (with `bytesDownloaded > 0`): show saved `LinearProgressIndicator`, `"ذخیره‌شده: ... از ..."`, `"ادامه دانلود"` (`requestModelDownload`), and `"پاک‌کردن فایل ناقص"` (`cancelModelDownload`).
      - `DownloadStatus.Failed`: show `NoticeBanner(errorFa, NoticeTone.Blocked)`; if `bytesDownloaded > 0`, show saved progress bar + `"ادامه دانلود"` + `"پاک‌کردن فایل ناقص"`, else `"تلاش دوباره"`.
      - Keep `LinearProgressIndicator(` and all existing guarded tokens unchanged.

- [x] **Step 4: Run full verification suite**
  - Run: `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` → Expected: `0 finding(s)`
  - Run: `.\gradlew.bat :app:testDebugUnitTest --offline --no-configuration-cache` → Expected: `BUILD SUCCESSFUL` (0 failures)
  - Run: `python tools/live_counts.py` → Expected: `rc=0`

- [x] **Step 5: Commit**
  - `git add app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt app/src/test/java/com/rialkhan/app/ui/viewmodel/OfflineModelsViewModelWiringTest.kt app/src/test/java/com/rialkhan/app/ui/screens/OfflineModelsUiGuardTest.kt`
  - `git commit -m "feat(offline): wire pause/resume controls and smart device advisor UI"`
