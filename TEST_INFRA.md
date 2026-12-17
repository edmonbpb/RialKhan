# E2E & Unit Test Infrastructure: RialKhan (ریال‌خوان)

## Test Philosophy
- **Requirement-driven**: tests are derived from `PRD.md`, `SPEC.md`, `TEST_PLAN.md`,
  `DESIGN_SYSTEM.md`, and the request file at `.agents/teamwork/ORIGINAL_REQUEST.md`. The request
  file lives under `.agents/teamwork/`; there is no copy at the repository root.
- **Execution**: local JVM unit tests run with
  `.\gradlew.bat :app:testDebugUnitTest --rerun --offline --no-configuration-cache`. No test
  reaches the network or needs the cloud lane: the app ships with `CloudFeatures.ENABLED = false`,
  so the suite pins the local-only behaviour (no sign-in gate, `BackupCard.Local` only, local
  `.rkb` backup) as well as the code kept behind the switch.
- **Layers**:
  - JUnit 4 (`junit` 4.13.2) pure JVM tests for math, parsing, decisions, and state machines.
  - Robolectric 4.16.1 tests where Android resources/context are needed (`isIncludeAndroidResources = true`).
  - Source-reading guard tests: pure JVM tests read the production Kotlin sources under
    `app/src/main` and assert structural facts (for example badge/row/question wiring in
    `ScanScreen.kt`, `SpeechRecognizer.CONFIDENCE_SCORES` and `peakRmsDb` in `SpeechHelper.kt`,
    no DNS resolver in the network layer, ProGuard keep rules for LiteRT-LM). These run in the same
    Gradle test task as the behaviour tests.
- **Current state (measured on disk at the time of writing, 2026-12-17)**:
  - `app/src/test`: 101 Kotlin test files, 102 test classes, 1,092 `@Test` methods.
  - `app/src/androidTest`: 7 instrumented test classes with 13 `@Test` methods plus two helper
    files (`UiScroll.kt`, `AppStateReset.kt`).
  - Repo gates: `tools/rtl_integrity.py`, `tools/doc_name_audit.py`,
    `tools/doc_citation_audit.py`, `tools/dex_key_scan.py`, aggregated by `tools/live_counts.py`.

## Feature Coverage Matrix
| # | Feature Area | Main test classes |
|---|--------------|-------------------|
| 1 | `PersianNumberUtil` core math and conversions | `PersianNumberUtilTest`, `PersianNumberUtilScaleTest`, `PersianNumberUtilAdversarialStressTest` |
| 2 | Persian grouping and money strings | `PersianGroupingSeparatorTest`, `MoneyStringIntegrityTest` |
| 3 | Online receipt scan and parsing | `ReceiptVisionScannerTest` |
| 4 | Dual-witness decision and scan UI guards | `WitnessComparisonTest`, `ScanWitnessUiGuardTest`, `ScanWitnessRemediationTest`, `ScanResultNoticeIsAboveFoldTest`, `ScanObstacleCardTest` |
| 5 | Voice input and refusal gate | `VoiceRoomNoiseAndLanguagePackExitTest`, `VoiceAvailabilityHonestyTest`, `SpeechVisibilityTest`, `VoiceFigureGlyphTest`, `VoiceNoKeyTurnNotHistoryTest` |
| 6 | Offline Gemma engine and model downloads | `LocalGemmaClientTest`, `GemmaModelCatalogTest`, `GemmaModelRepositoryTest`, `OfflineModelUiTest`, `OfflineModelsUiGuardTest`, `OfflineModelsViewModelWiringTest`, `OfflineModeWiringTest`, `LiteRtLmProguardRulesTest` |
| 7 | Local-only switch and backup | `CloudFeaturesTest`, `BackupTabVisibilityTest`, `CloudOffBackupTest`, `LocalBackupBannerStaysWithItsCardTest`, `BackupActionSelectionTest`, `BackupResultNoticeIsInsideScrolledContentTest` |
| 8 | Room persistence and repositories | `RoomDatabaseSanityTest`, `HistoryPersistenceIntegrationTest`, `HistorySearchRowTest`, `ReceiptMediaStoreTest`, `ReceiptMediaBudgetTest` |
| 9 | Network, proxy and key handling | `GeminiProbeHonestyTest`, `GeminiProbeNoKeyGuardTest`, `GeminiKeyFormatTest`, `GeminiModelDiscoveryTest`, `GeminiBusyRetryAndFailureHonestyTest`, `GeminiQuotaVersusBusyTest`, `NoAntiSanctionResolverTest`, `NoDnsRouteUiTest`, `StaleDnsCopyGuardTest` |
| 10 | Assistant chat and voice | `AssistantScreenDecisionsTest`, `AssistantScreenAvatarAndVoiceKeyTest`, `ChatPromptGuardTest`, `ChatErrorBannerNotHistoryTest`, `ChatHistorySearchTest`, `MicRouteDisclosureHonestyTest`, `CloudVoiceMappingTest`, `CloudVoicePlayerTest` |
| 11 | App lock and access state | `AppLockManagerTest`, `AccessStateManagerTest`, `LockChoiceMappingTest` |
| 12 | Theme and visual contract | `ThemeContractTest` |
| 13 | Cloud lane code kept behind the switch | `CloudBackupProtocolTest`, `CloudDataKeyTest`, `AccountControllerTest`, `AccountControllerSignOutTest`, `AccountValidationTest`, `CredentialManagerClearStateTest`, `BackupOutcomeTest`, `DriveAccountCardTest`, `DriveKeyRingDecisionTest`, `DriveSendBusyStateTest`, `RestoreCommitBoundaryGuardTest`, `LocalRestoreCommitBoundaryGuardTest`, `PreRestoreSnapshotPruningTest` |

## Test Vectors & Acceptance Criteria
### Mathematical Test Matrix (vectors from TEST_PLAN.md)
1. `0` Rial -> `0` Toman -> "صفر تومان"
2. `5` Rial -> `0` Toman + remainder 5 -> "نیم تومان (پنج ریال)"
3. `10` Rial -> `1` Toman -> "یک تومان تمام"
4. `95` Rial -> `9` Toman + remainder 5 -> "نه و نیم تومان (نود و پنج ریال)"
5. `1,000` Rial -> `100` Toman -> "یکصد تومان تمام"
6. `10,000` Rial -> `1,000` Toman -> "یک هزار تومان تمام"
7. `100,000` Rial -> `10,000` Toman -> "ده هزار تومان تمام"
8. `1,000,000` Rial -> `100,000` Toman -> "یکصد هزار تومان تمام"
9. `10,000,000` Rial -> `1,000,000` Toman -> "یک میلیون تومان تمام"
10. `100,000,000` Rial -> `10,000,000` Toman -> "ده میلیون تومان تمام"
11. `1,000,000,000` Rial -> `100,000,000` Toman -> "یکصد میلیون تومان تمام"
12. `10,000,000,000` Rial -> `1,000,000,000` Toman -> "یک میلیارد تومان تمام"
13. `12,500,000,000` Rial -> `1,250,000,000` Toman -> "یک میلیارد و دویست و پنجاه میلیون تومان تمام" (64-bit `Long`)
14. `1,000,000,000,000` Rial -> `100,000,000,000` Toman -> "یکصد میلیارد تومان تمام"
15. `1,000,000,000,000,000` Rial -> `100,000,000,000,000` Toman -> "یکصد تریلیون تومان تمام"
16. `1,000,000,000,000,000,000` Rial -> `100,000,000,000,000,000` Toman -> "یکصد کادریلیون تومان تمام"

### Scan and Confirmation Scenarios
- A tracking code is the only metadata field shown in Persian digits: `trackingCodeDisplayFa`
  maps digits only, leaving punctuation (commas, hyphens) untouched, and returns nothing for
  `null`/blank input. Store name and date time are shown raw, never routed through a digit
  converter.
- `WitnessState.Single` is a confirmation state: `Single` carries the confirm badge
  (`WitnessConfirmBadgeFa`, never the "definite" badge) and asks the single-witness question
  (`amountConfirmQuestionFa`, `SingleWitnessConfirmQuestionFa`), while the above-threshold
  question belongs to `NeedsManualConfirm` and `DualDisagree`.
- A lone reading (`WitnessState.Single`), `NeedsManualConfirm` and `DualDisagree` all stay inside
  the `needsConfirmation` headline until the user confirms the amount.
- `WitnessVerdict` compares the two readings with no tolerance: only equal numbers agree.

### Voice Noise and Confidence Scenarios
- `transcriptionRejection` refuses with `EngineRefused` when the recogniser reports an engine
  error code, and with `NothingRecognised` for a blank transcript; these checks win over the
  confidence/RMS gate.
- Engine-reported confidence below the provisional `MinimumConfidenceScore` (0.45f) is refused
  as `LowConfidenceOrNoise`; confidence at or above it passes.
- A reported session peak below the provisional `MinimumPeakRmsDb` (0 dB) is refused as
  `LowConfidenceOrNoise`; at or above it passes.
- When the device reports neither confidence nor RMS (`null`), short valid Persian or numeric
  transcripts are not blocked.
- Every refusal produces a Persian message with no digits, no Arabic yeh/kaf/teh-marbuta letters
  (U+064A, U+0643, U+0629), at most 160
  code points, and the clause that nothing was sent to the conversation; the new
  `LowConfidenceOrNoise` message starts with `LowConfidenceOrNoiseFa` and differs from the other
  two.

### Local Only Scenarios
- With `CloudFeatures.ENABLED = false`: `showsAccountGate` is false, the backup tab shows only
  `BackupCard.Local` (`visibleBackupCards`), Drive/auto-backup entry points in `MainViewModel`
  are inert, and local backup/restore keeps working through the `.rkb` archive.
- With the switch flipped to true in a unit test parameter, the gate and the Drive card return
  and the kept cloud backup protocol tests still describe the contract.

## Instrumented Suite (device)
Instrumented classes live under `app/src/androidTest`: `MoneyConversionTest`,
`HistoryPersistenceTest`, `CopyBadgeExpiryTest`, `AccessGateTest`, `SignOutFollowsTheCardTest`,
`DriveSendResultTest`, `ChimeTrackInitProbeTest`, with helpers `UiScroll` and `AppStateReset`.
They are run on the owner's handset with `adb shell am instrument` (never a task that wipes app
data), matching the local-only state where the Google Drive card is hidden and keeping the
Drive/sign-out cases meaningful only when the cloud lane is enabled. Release verification uses
`tools/dex_key_scan.py` to confirm zero key occurrences and signature verification of
`app-release.apk`.

## Build & Tool Versions
- Kotlin 2.4.0, Android Gradle Plugin 9.1.1, Gradle wrapper 9.3.1, KSP 2.3.5.
- `minSdk` 24, `targetSdk` 36, `compileSdk` 36 (minor API 1), Java 11.
- Test libraries: JUnit 4.13.2, Robolectric 4.16.1, `kotlinx-coroutines-test` 1.10.2,
  AndroidX Test core 1.6.1, runner 1.6.2, Espresso 3.7.0, Compose UI test (BOM 2024.09.00).
- App libraries touched by tests: Room 2.7.0, LiteRT-LM `litertlm-android` 0.20.1, WorkManager
  2.11.2, OkHttp 4.10.0, Gson 2.11.0, Firebase BoM 34.17.0 (cloud lane, disabled by default).
