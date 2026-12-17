# Project: RialKhan (ریال‌خوان) Native Android Application

## Overview
RialKhan is a Persian-language (RTL) Android app for reading receipt amounts from a photo, converting
Rial/Toman, keeping a receipt history, and talking to a Gemini-backed assistant by text or voice.
The app ships **local-only**: one compile-time switch, `CloudFeatures.ENABLED = false`, turns off the
Google Drive + Firebase lane. With the switch off there is no sign-in gate (`showsAccountGate`),
the app opens straight on the shell, and the backup tab offers only the local backup file
(`BackupCard.Local` via `visibleBackupCards`), a `.rkb` archive written on the phone. The Drive and
account code and dependencies remain in the tree behind the switch; the committed plan for this
state is `docs/superpowers/plans/2026-12-16-local-only-backup.md`.

## Architecture
- **Language & Platform**: Kotlin 2.4.0, Android Gradle Plugin 9.1.1, Gradle wrapper 9.3.1, Kotlin
  DSL build. `compileSdk` 36 (minor API 1), `targetSdk` 36, `minSdk` 24, Java 11. Application id
  `com.rialkhan.app`, versionName 2.1.0, versionCode 2; the debug build uses the `.rkdev` suffix
  and its own debug signing config. Version catalog: `gradle/libs.versions.toml`.
- **UI**: Jetpack Compose (BOM 2024.09.00) with Material 3, six bottom-bar/advanced destinations
  (`AppScreen`), eight product themes (`AppThemeMode` skins, each with night/day palettes) plus
  `DayNightMode`, Persian typography (Vazirmatn, Markazi Text, Rubik in `res/font`) with font
  scaling and RTL layout. Theme state lives in `Theme.kt`, `Color.kt`, `Dimens.kt`,
  `ThemeMode.kt`, `AppTypographyConfig.kt`.
- **Screens**: `MainActivity` hosts the shell; `ScanScreen` (camera preview through
  `ReceiptCameraPreview`/`CameraRange`, gallery pick, reading card, witness badge, confirmation
  row), `ManualInputScreen` (amount entry, quick chips, copy/share, speech), `AssistantScreen`
  (chat), `HistoryScreen` (search, filters, export, delete), `SettingsScreen` (theme/font, API
  keys, local backup card, lock), `NetworkSettingsScreen` (proxy and live probe).
  Account screens (`LoginScreen`, `VerifyPendingScreen`, `AccountStrings`) exist in the tree but
  are not shown while `CloudFeatures.ENABLED = false`.
- **Local persistence**: Room 2.7.0 (KSP 2.3.5), `AppDatabase`, entities `HistoryItemEntity`,
  `ChatMessageEntity`, `ReceiptMediaEntity`, DAOs `HistoryDao`, `ChatDao`, `ReceiptMediaDao`, with
  coroutines/Flow repositories `HistoryRepository`, `ChatRepository` and `HistoryMapper`.
  Receipt images are stored by `ReceiptMediaStore`; `ImageEncoder` prepares frames for upload.
- **Core math engine**: `PersianNumberUtil` in `domain/engine` — 64-bit `Long` arithmetic,
  Rial-to-Toman conversion (`ConversionResult`) with half-toman remainder, Persian number words
  up to quadrillions, Latin/Persian/Arabic digit normalization, comma grouping.
- **Receipt scan (online)**: `ReceiptVisionScanner` in `domain/vision` sends one encoded frame to
  Gemini through `GeminiClient` and parses/validates the answer as pure JVM functions. A reading
  carries a dual-witness verdict: `WitnessState` (`Single`, `Dual`, `DualDisagree`,
  `NeedsManualConfirm`), `WitnessVerdict`, `ReadingEngine`, `AmountUnit`,
  `VisionUnavailableReason`, and `ReceiptReading`. The result card in `ScanScreen` shows the
  tracking code in Persian digits only (`trackingCodeDisplayFa`) while store name and date stay
  raw, marks a lone reading with the confirm badge, and asks the witness-appropriate question via
  `amountConfirmQuestionFa` (`SingleWitnessConfirmQuestionFa` for a missing second witness, the
  above-threshold sentence for `NeedsManualConfirm`).
- **Receipt scan (offline Gemma)**: Gemma models run on device over LiteRT-LM
  (`litertlm-android` 0.20.1). `domain/offline/` holds `VisionTextGateway` (with
  `GeminiVisionTextGateway`, `AiMode`, `AiModeResolver`, `ScanEnginePreference`),
  `GemmaModelCatalog`, `DeviceCapabilityInspector`, `OfflineModelUi`; `data/offline/` holds
  `GemmaModelRepository`, `LocalGemmaClient` (with `LiteRtGemmaEngineFactory`),
  `ModelDownloadWorker` and `GemmaModelStorage`. WorkManager (`work-runtime-ktx` 2.11.2) keeps
  multi-gigabyte model downloads resumable. `AiModeResolver` picks the cloud or on-device text
  gateway from the user's `ScanEnginePreference` and device capability.
- **Voice**: `SpeechHelper` (`SpeechRecognizer` wrapping `transcriptFlow`, TTS) with the pure
  refusal gate `transcriptionRejection`: `TranscriptionRejection` has `NothingRecognised`,
  `EngineRefused` and `LowConfidenceOrNoise`. A reported confidence below the provisional
  `MinimumConfidenceScore` (0.45f) or a reported session peak below the provisional
  `MinimumPeakRmsDb` (0 dB) refuses the result with the `LowConfidenceOrNoiseFa` message; when the
  device reports neither figure (`null`) short valid Persian speech is not blocked. Live voice and
  cloud voice live in `LiveVoiceManager` and `CloudVoicePlayer` with `GeminiSpeechClient`;
  `ChimePlayer`, `ChimeSynth`, `VoiceWaveform` and `VoiceCustomizationSheet` cover feedback and
  customization.
- **Network**: `AppNetworkManager` builds the OkHttp client with `NetworkConfig` (optional HTTP or
  SOCKS5 proxy via `ProxyType`); there is no custom DNS resolver in the tree. `NetworkSettingsScreen`
  and `MainViewModel` expose proxy settings and the live Gemini key probe (`KeyProbeResult`,
  `GeminiProbeVerdict`, `GeminiQuotaAnswers`). `GeminiClient` talks to `gemini-2.5-flash` (model
  discovery supported) and holds the user's API key from `UserApiKeyManager`/`SealedApiKeyStore`;
  release builds ship an empty key.
- **Cloud lane (disabled by the switch)**: account and Drive code stays compiled — `auth/account/`
  (`AccountGateway`, `FirebaseAccountGateway`, `AccountValidation`, `GoogleClaimChecks`,
  `GoogleSignInAccountSource`), `CloudBackupEngine`, `GoogleDriveSyncManager`, `CloudDataKey`,
  `DriveTokenSource`, `GoogleDriveTokenSource`, `GoogleIdentityLauncher`, `GoogleSignInLauncher`,
  and `ui/account/AccountController`. Credential Manager + Google ID + Firebase Auth dependencies
  remain declared in `app/build.gradle.kts`.
- **OS isolation & app lock**: `AndroidManifest.xml` keeps `launchMode="singleTask"` and
  `taskAffinity=""`; permissions cover camera, internet, network state, microphone, foreground
  data-sync and notifications. `AppLockManager` (`LockChoice`, `AuthMethod`),
  `AccessStateManager` and the lock UI protect the app; `ThemePreferencesManager` stores user
  preferences; `RialKhanApp` is an empty `Application` class.

## Feature Inventory
| # | Feature | Description | Source |
|---|---------|-------------|--------|
| 1 | Build & app shell | Kotlin DSL build, version catalog, `MainActivity`, `AppScreen` navigation, `RialKhanApp` | `app/build.gradle.kts`, `gradle/libs.versions.toml` |
| 2 | Local Only switch | `CloudFeatures.ENABLED = false`, `showsAccountGate`, `visibleBackupCards`, local `.rkb` backup only | `util/CloudFeatures.kt`, `SettingsScreen.kt` |
| 3 | Room persistence | Entities, DAOs, repositories, receipt media store, DB sanity | `data/local/`, `data/repository/`, `data/media/` |
| 4 | Rial/Toman math engine | `PersianNumberUtil`: conversions, half-toman remainder, words, digit maps, grouping | `domain/engine/PersianNumberUtil.kt` |
| 5 | Online receipt scan | `ReceiptVisionScanner` over `GeminiClient`, strict parsing, `AmountUnit` honesty | `domain/vision/ReceiptVisionScanner.kt` |
| 6 | Dual-witness confirmation | `WitnessState`/`WitnessVerdict`; ScanScreen badges, confirmation row and per-state question | `domain/vision/ReceiptVisionScanner.kt`, `ui/screens/ScanScreen.kt` |
| 7 | Offline Gemma scan | `VisionTextGateway`, `AiModeResolver`, `LocalGemmaClient` on LiteRT-LM, model catalog and resumable downloads | `domain/offline/`, `data/offline/` |
| 8 | Manual input | Numeric entry, quick amount chips, copy/share, TTS, Persian digit display | `ui/screens/ManualInputScreen.kt` |
| 9 | Assistant chat | Gemini chat with history, quota/busy messaging, receipt photo attachment | `ui/screens/AssistantScreen.kt`, `data/network/GeminiClient.kt` |
| 10 | Voice input | `SpeechHelper` (`SpeechRecognizer` + TTS), confidence/RMS noise gate (`TranscriptionRejection`) | `util/SpeechHelper.kt` |
| 11 | Live & cloud voice | `LiveVoiceManager`, `CloudVoicePlayer`, `GeminiSpeechClient` | `util/LiveVoiceManager.kt`, `util/CloudVoicePlayer.kt` |
| 12 | Network settings | Proxy configuration (`NetworkConfig`, `ProxyType`), live key probe | `data/network/AppNetworkManager.kt`, `ui/screens/NetworkSettingsScreen.kt` |
| 13 | API key handling | `UserApiKeyManager`, `SealedApiKeyStore`, `GeminiKeyFormat`, `KeyWizardCard` | `util/UserApiKeyManager.kt` |
| 14 | History | Search, filters, text export, deletion, media cleanup | `ui/screens/HistoryScreen.kt` |
| 15 | Settings & backup | Theme/font tab, API keys tab, local backup card, lock, about | `ui/screens/SettingsScreen.kt` |
| 16 | Design system | Eight `AppThemeMode` skins, `DayNightMode`, Persian fonts, `GlassComponents`, `UiKit` | `ui/theme/`, `ui/components/` |
| 17 | App lock | `AppLockManager` (biometric / device credential), `AccessStateManager` | `util/AppLockManager.kt` |
| 18 | Cloud lane (off) | Account gate, Google Drive backup/restore, sealed data key — behind `CloudFeatures.ENABLED` | `auth/`, `ui/account/` |
| 19 | Tests | 101 JVM test files (102 test classes, 1,092 `@Test` methods) plus instrumented suite | `app/src/test`, `app/src/androidTest` |

## Milestones
| # | Name | Scope | Status |
|---|------|-------|--------|
| M1 | Infrastructure & persistence | Gradle Kotlin DSL, manifest isolation, Room entities/DAOs, repositories | DELIVERED |
| M2 | Calculation engine | `PersianNumberUtil` conversions, words, digit normalization | DELIVERED |
| M3 | Receipt reading | Online `ReceiptVisionScanner`, dual-witness states, offline Gemma via LiteRT-LM | DELIVERED |
| M4 | UI & design system | Eight themes, Persian typography, screens, camera preview, settings tabs | DELIVERED |
| M5 | Voice & assistant | `SpeechHelper` + noise/confidence gate, TTS, live voice, Gemini chat | DELIVERED |
| M6 | Local-only operation | `CloudFeatures.ENABLED = false`, local `.rkb` backup, no sign-in gate | DELIVERED |
| M7 | Tests & release packaging | JVM suite green, signed release APK/AAB, key-free release dex | DELIVERED |

## Interface Contracts
### Data & Domain Model Contracts
```kotlin
package com.rialkhan.app.data.model

data class ConversionResult(
    val rialAmount: Long,
    val tomanAmount: Long,
    val remainderRial: Long,
    val tomanWords: String,
    val rialWords: String,
    val formattedToman: String,
    val formattedRial: String
)

data class OcrCandidate(
    val amount: Long,
    val formattedText: String,
    val confidence: Int,
    val boundingBox: android.graphics.Rect? = null,
    val label: String? = null,
    val currencyUnit: String? = null
)
```

### Calculation Engine Contract
```kotlin
package com.rialkhan.app.domain.engine

object PersianNumberUtil {
    fun toPersianDigits(input: String): String
    fun toEnglishDigits(input: String): String
    fun formatWithCommas(number: Long): String
    fun convertRialToToman(rial: Long): ConversionResult
    fun numberToPersianWords(number: Long): String
    fun parseAmount(input: String): Long?
}
```

### Scan Witness Contract
```kotlin
package com.rialkhan.app.domain.vision

enum class WitnessState { Single, Dual, DualDisagree, NeedsManualConfirm }
enum class WitnessVerdict { Agree, Disagree }
```

### Voice Refusal Contract
```kotlin
package com.rialkhan.app.util

enum class TranscriptionRejection { NothingRecognised, EngineRefused, LowConfidenceOrNoise }

fun transcriptionRejection(
    rawTranscript: String?,
    engineErrorCode: Int?,
    confidenceScore: Float? = null,
    peakRmsDb: Float? = null,
): TranscriptionRejection?
```

### Local Only Switch Contract
```kotlin
package com.rialkhan.app.util

object CloudFeatures {
    const val ENABLED: Boolean = false
}

fun showsAccountGate(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean
```

## Code Layout
```
rial kahn repo-qoder/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── docs/
│   └── superpowers/plans/2026-12-16-local-only-backup.md
├── tools/                      (audit gates: rtl_integrity.py, doc_name_audit.py,
│                                doc_citation_audit.py, live_counts.py, dex_key_scan.py, ...)
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/fonts/FONT_LICENSES.txt
        │   ├── res/            (font/, values/, values-night/, drawable/, mipmap-*/)
        │   └── java/com/rialkhan/app/
        │       ├── MainActivity.kt
        │       ├── RialKhanApp.kt
        │       ├── auth/       (CloudFeatures-gated Drive lane, account/, CloudBackupEngine.kt,
        │       │                GoogleDriveSyncManager.kt, CloudDataKey.kt, ...)
        │       ├── data/
        │       │   ├── local/  (AppDatabase.kt, dao/, entity/)
        │       │   ├── mapper/ (HistoryMapper.kt)
        │       │   ├── media/  (ReceiptMediaStore.kt)
        │       │   ├── model/  (ConversionResult.kt, OcrCandidate.kt, OcrResult.kt)
        │       │   ├── network/ (AppNetworkManager.kt, GeminiClient.kt, GeminiSpeechClient.kt,
        │       │   │             GeminiQuotaAnswers.kt, NetworkConfig.kt)
        │       │   ├── offline/ (GemmaModelRepository.kt, LocalGemmaClient.kt, ModelDownloadWorker.kt)
        │       │   └── repository/ (HistoryRepository.kt, ChatRepository.kt)
        │       ├── domain/
        │       │   ├── engine/ (PersianNumberUtil.kt)
        │       │   ├── offline/ (DeviceCapabilityInspector.kt, GemmaModelCatalog.kt,
        │       │   │             OfflineModelUi.kt, VisionTextGateway.kt)
        │       │   └── vision/ (ReceiptVisionScanner.kt)
        │       ├── ui/
        │       │   ├── account/ (AccountController.kt)
        │       │   ├── camera/  (ReceiptCameraPreview.kt)
        │       │   ├── components/ (UiKit.kt, GlassComponents.kt, CameraRange.kt, ...)
        │       │   ├── navigation/ (AppScreen.kt)
        │       │   ├── screens/ (ScanScreen.kt, ManualInputScreen.kt, AssistantScreen.kt,
        │       │   │              HistoryScreen.kt, SettingsScreen.kt, NetworkSettingsScreen.kt,
        │       │   │              ScrollAnchor.kt, account/)
        │       │   ├── theme/   (Theme.kt, Color.kt, Dimens.kt, ThemeMode.kt, AppTypographyConfig.kt)
        │       │   └── viewmodel/ (MainViewModel.kt)
        │       └── util/        (SpeechHelper.kt, LiveVoiceManager.kt, CloudVoicePlayer.kt,
        │                        CloudFeatures.kt, AppLockManager.kt, AccessStateManager.kt,
        │                        UserApiKeyManager.kt, ChimePlayer.kt, ImageEncoder.kt, ...)
        ├── test/java/com/rialkhan/app/    (101 Kotlin test files, 1,092 @Test methods)
        └── androidTest/java/com/rialkhan/app/ (instrumented suite + helpers)
```

## Build & Verification (no secrets in output)
- JVM unit tests: `.\gradlew.bat :app:testDebugUnitTest --rerun --offline --no-configuration-cache`.
- Release artifacts: `.\gradlew.bat :app:assembleRelease :app:bundleRelease --offline --no-configuration-cache`
  (release signing is configured from `KEYSTORE_PATH`, `STORE_PASSWORD`/`KEYSTORE_PASSWORD`,
  `KEY_PASSWORD`/`KEYSTORE_KEY_PASSWORD`, `KEYSTORE_ALIAS`; absent credentials leave the build
  unsigned but green, or fail only release-signing tasks when partially set).
- Static gates: `tools/rtl_integrity.py`, `tools/doc_name_audit.py`, `tools/doc_citation_audit.py`,
  `tools/live_counts.py`, `tools/dex_key_scan.py`.
