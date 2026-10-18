# Project: RialKhan (ریال‌خوان) Native Android Application

## Architecture
- **Language & Platform**: Kotlin 2.0.20, Android SDK (minSdk=24, targetSdk=35, compileSdk=35), Java 17.
- **Build System**: Gradle 8.7 with Kotlin DSL (`build.gradle.kts`, `settings.gradle.kts`, `gradle/wrapper/`).
- **UI Framework**: Jetpack Compose (BOM 2024.09.02) with Material 3, Dynamic Persian Typography (Vazirmatn, Markazi, Rubik), 8 Visual Themes (Light Ergonomic / Dark OLED).
- **Local Persistence**: Room Database 2.6.1 (`HistoryItemEntity`, `ChatMessageEntity`, Reactive DAOs with Kotlin Coroutines/Flow).
- **Core Math Engine**: `PersianNumberUtil` with 64-bit `Long` precision, Rial-to-Toman conversion with half-toman handling, full Persian wording up to Quadrillions, numeral conversions (Latin, Arabic, Persian), 3-digit comma separation.
- **Offline ML Kit OCR**: `ReceiptOcrProcessor` (حذف 2026-10-19) utilizing Google ML Kit Text Recognition with regex filters for 16-digit cards, dates, IBANs, multi-candidate selection, and confidence scoring (+40 label, +30 unit, +20 font size).
- **Anti-Sanction Network**: `AppNetworkManager` with custom UDP/TCP port 53 DNS resolver (`CustomServerDns` supporting Shecan, Electro, 403, Cloudflare with 10-minute cache) -- **measured 2026-10-15:** `CustomServerDns` has zero hits in this tree and is no longer a name here; the resolver that ships is `AntiSanctionDns` (`app/src/main/java/com/rialkhan/app/data/network/AntiSanctionDns.kt:17` `open class AntiSanctionDns`), and the provider list lives in `DnsConfig` beside it., SOCKS5/HTTP Proxy routing, and Direct connection.
- **AI & Voice Services**: `GeminiChatService` -- **measured 2026-10-15:** `GeminiChatService` has zero hits here too -- it was never a name in this tree; the client that ships is `GeminiClient` (`app/src/main/java/com/rialkhan/app/data/network/GeminiClient.kt:445` `class GeminiClient`). targeting `gemini-2.5-flash` with transparent live ping probe (reporting genuine HTTP 403 sanction status with red indicator), 2-way voice assistant (Android TTS & SpeechRecognizer).
- **Single Task & OS Protection**: `launchMode="singleTask"` and `taskAffinity=""` in `AndroidManifest.xml` to prevent cloning and dual-messenger issues.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Gradle & Architecture Setup | Modular Kotlin DSL build files, Gradle wrapper, package `com.rialkhan.app`, AGP 8.5.2, Java 17 | M1 | SPEC.md §1 |
| 2 | Room Persistence Layer | `HistoryItemEntity`, `ChatMessageEntity`, DAOs, `AppDatabase` with Coroutines/Flow | M1 | SPEC.md §5 |
| 3 | Manifest & OS Isolation | `AndroidManifest.xml` with `singleTask`, `taskAffinity=""`, required permissions (CAMERA, INTERNET, RECORD_AUDIO) | M1 | SPEC.md §6 |
| 4 | Mathematical Calculation Engine | `PersianNumberUtil` with 100% precision, Rial/Toman conversions, odd remainder ("نیم تومان"), 3-digit commas | M2 | SPEC.md §2, TEST_PLAN.md §1 |
| 5 | Persian Word Conversion | Fluent Persian words up to Millions, Billions, Trillions, and Quadrillions | M2 | SPEC.md §2, TEST_PLAN.md §1 |
| 6 | Numeral Normalization | Bidirectional conversion between Latin, Persian, and Arabic digits | M2 | SPEC.md §2 |
| 7 | Offline ML Kit OCR Pipeline | Local text recognition on camera frames/bitmaps | M2 | SPEC.md §3 |
| 8 | OCR Sensitive Data Filtering | Regex filtering of 16-digit bank cards, dates, and IBANs | M2 | SPEC.md §3, TEST_PLAN.md §2 |
| 9 | OCR Multi-Candidate Scoring | Confidence scoring algorithm (+40 label, +30 unit, +20 size) and multi-amount selection | M2 | SPEC.md §3 |
| 10 | Custom UDP/TCP DNS Resolver | Port 53 resolver for Shecan, Electro, 403, Cloudflare with 10-min cache and TCP fallback | M3 | SPEC.md §4 |
| 11 | Network Mode Manager | DNS, Proxy (SOCKS5/HTTP), and Direct modes with OkHttp client integration | M3 | SPEC.md §4 |
| 12 | Live Gemini Ping Probe | Real HTTP probe to Gemini endpoint reporting transparent 403 sanction status (never faked) | M3 | SPEC.md §4, TEST_PLAN.md §3 |
| 13 | Gemini 2.5 Flash Client | AI financial assistant with Persian system prompt and receipt analysis | M3 | SPEC.md §4 |
| 14 | Two-Way Voice Assistant | Text-to-Speech (TTS) for amounts and SpeechRecognizer for Persian voice input | M3 | TASKS.md §3.4 |
| 15 | Design System & Token Engine | 8-px grid, dimensions, corner radiuses, Light Ergonomic (#F1F5F9) & Dark OLED (#0A0F1D) palettes | M4 | DESIGN_SYSTEM.md §1-2 |
| 16 | 8 Visual Theme Palettes | Glassmorphic, Neumorphic, Cyberpunk, Luxury Gold, Neobrutalism, Swiss Minimal, Persian Heritage, Cosmic Aurora | M4 | DESIGN_SYSTEM.md §3 |
| 17 | Core UI Components | `GlassCard`, `GlassSurface`, `FloatingFinancialIsland`, TopBar, NavigationBar, touch targets >= 48dp | M4 | DESIGN_SYSTEM.md §4-5 |
| 18 | Dynamic Persian Typography | Vazirmatn, Markazi, Rubik font integration, RTL layout, font scaling slider (88%-130%) | M4 | DESIGN_SYSTEM.md §6 |
| 19 | ScanScreen | Live camera viewfinder, receipt bounding box guide, gallery picker, flash toggle, candidate selection | M5 | SPEC.md §7 |
| 20 | ManualInputScreen | Large numeric input, quick amount buttons (+100k, +1m, +10m, +100m, +000), copy, share, TTS audio | M5 | SPEC.md §7 |
| 21 | AssistantScreen | Gemini chat interface, receipt photo attachment for analysis, voice conversation mode | M5 | SPEC.md §7 |
| 22 | HistoryScreen | Transaction history list, search, filter (Scan/Manual), text export, deletion | M5 | SPEC.md §7 |
| 23 | SettingsScreen | 4 tabs (Theme & Font preview, Anti-sanction network & live ping, API keys, About & backup) | M5 | SPEC.md §7 |
| 24 | Unit & Math Engine Test Suite | Comprehensive JUnit tests matching all vectors in TEST_PLAN.md | M6 | TEST_PLAN.md §1-4 |
| 25 | Build Verification & Packaging | `./gradlew :app:testDebugUnitTest` and `./gradlew :app:assembleDebug` passing with zero errors | M6 | ORIGINAL_REQUEST.md |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Infrastructure & Persistence | Gradle Kotlin DSL setup, Room Database entities & DAOs, AndroidManifest configs | none | DELIVERED |
| M2 | Core Calculation & OCR | `PersianNumberUtil`, numeral/word converters, `ReceiptOcrProcessor` (حذف 2026-10-19) with filters & scoring | M1 | DELIVERED |
| M3 | Anti-Sanction Network & AI | `AntiSanctionDns` (this cell named `CustomServerDns`, which has zero hits in the tree), `AppNetworkManager`, real Gemini ping probe via `GeminiClient` (this cell named `GeminiChatService`, zero hits here too), 2-way voice | M1 | DELIVERED |
| M4 | Design System & UI Engine | 8 themes Dark/Light, `GlassCard`, `FloatingFinancialIsland`, Persian typography, RTL layout | M1 | DELIVERED |
| M5 | Jetpack Compose Application Screens | ScanScreen, ManualInputScreen, AssistantScreen, HistoryScreen, SettingsScreen, App Navigation | M2, M3, M4 | DELIVERED |
| M6 | Integration, Testing & Packaging | Pass 100% unit tests & test vectors, assembleDebug APK build verification, Forensic Audit | M5 | DELIVERED |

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
    val label: String? = null
)

enum class NetworkMode { DIRECT, DNS, PROXY }
enum class DnsProvider { SHECAN, ELECTRO, DNS403, CLOUDFLARE, CUSTOM }
enum class PingStatus { IDLE, TESTING, SUCCESS_UNBLOCKED, SANCTION_BLOCKED, ERROR }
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

### Network Manager Contract
```kotlin
package com.rialkhan.app.data.network

interface NetworkManager {
    fun setMode(mode: NetworkMode)
    fun setDnsProvider(provider: DnsProvider)
    fun setProxy(host: String, port: Int, isSocks5: Boolean)
    suspend fun probeGeminiPing(): PingResult
    fun getOkHttpClient(): okhttp3.OkHttpClient
}
```

## Code Layout
```
c:\Users\edmon\Desktop\rial kahn repo\
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradle/
│   └── wrapper/
│       ├── gradle-wrapper.properties
│       └── gradle-wrapper.jar
├── gradlew
├── gradlew.bat
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/
        │   │   └── fonts/
        │   │       ├── vazirmatn.ttf
        │   │       ├── markazi_text.ttf
        │   │       └── rubik.ttf
        │   ├── res/
        │   │   ├── values/
        │   │   └── mipmap/
        │   └── java/com/rialkhan/app/
        │       ├── MainActivity.kt
        │       ├── RialKhanApp.kt
        │       ├── data/
        │       │   ├── local/
        │       │   │   ├── AppDatabase.kt
        │       │   │   ├── dao/
        │       │   │   └── entity/
        │       │   ├── model/
        │       │   └── network/
        │       │       ├── CustomServerDns.kt
        │       │       ├── AppNetworkManager.kt
        │       │       └── GeminiChatService.kt
        │       ├── domain/
        │       │   ├── engine/
        │       │   │   └── PersianNumberUtil.kt
        │       │   └── ocr/
        │       │       └── ReceiptOcrProcessor.kt
        │       └── ui/
        │           ├── theme/
        │           │   ├── Color.kt
        │           │   ├── Theme.kt
        │           │   └── Type.kt
        │           ├── components/
        │           │   ├── GlassCard.kt
        │           │   ├── FloatingFinancialIsland.kt
        │           │   └── TopAppBar.kt
        │           ├── screens/
        │           │   ├── scan/
        │           │   ├── manual/
        │           │   ├── assistant/
        │           │   ├── history/
        │           │   └── settings/
        │           └── navigation/
        └── test/
            └── java/com/rialkhan/app/
                ├── PersianNumberUtilTest.kt
                ├── ReceiptOcrProcessorTest.kt
                └── AppNetworkManagerTest.kt
```
