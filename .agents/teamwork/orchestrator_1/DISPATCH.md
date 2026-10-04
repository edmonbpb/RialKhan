## 2026-10-03T16:30:57Z
You are the Project Orchestrator for the native Android application "RialKhan" (ریال‌خوان).

Working Directory: c:\Users\edmon\Desktop\rial kahn repo
Your Coordination Directory: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1

You must strictly follow the project requirements and reference documents located at the root of the project:
- ORIGINAL_REQUEST.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
- PRD.md: Product Requirements Document
- SPEC.md: Architectural & Technical Specification
- TASKS.md: Task checklist covering all 6 development phases
- DESIGN_SYSTEM.md: Color tokens, 8-px grid, 8 themes (Glassmorphic, Neumorphic, Cyberpunk, Luxury Gold, Neobrutalism, Swiss Minimal, Persian Heritage, Cosmic Aurora) with Light/Dark ergonomic palettes and GlassCard components
- TEST_PLAN.md: Mathematical test matrix vectors, bank receipt OCR test scenarios, live ping probes, unit tests

Key Requirements:
1. R1: Modular standard Android Kotlin & Gradle Kotlin DSL (build.gradle.kts, settings.gradle.kts, gradle/wrapper). Room database (HistoryItemEntity, ChatMessageEntity, reactive DAOs with Coroutines/Flow). AndroidManifest.xml with launchMode="singleTask" and taskAffinity="" and all required permissions.
2. R2: Core financial calculation engine (PersianNumberUtil) with 100% precision, fluent Persian word conversion up to trillions/quadrillions, Persian/Arabic numerals, 3-digit comma separation. Local offline OCR pipeline with Google ML Kit Text Recognition, filtering 16-digit card numbers & dates, confidence scoring, multi-candidate amount selection.
3. R3: Anti-sanction network module (AppNetworkManager) supporting DNS (custom UDP/TCP port 53 resolver for Shecan, Electro, 403, Cloudflare with 10-minute cache), PROXY (SOCKS5 and HTTP compatible with V2Ray/Clash), and DIRECT. Real live ping probe to Gemini endpoint reporting actual 403 status transparently (never faked). Gemini 2.5 Flash client with Persian financial system prompt and 2-way voice assistant (TTS & speech recognition).
4. R4: UI/UX Engine with GlassCard, GlassSurface, Floating Financial Island, 8 themes in Dark/Light ergonomic WCAG palettes, dynamic Persian typography (Vazirmatn, Markazi, Rubik) scale 88%-130%, touch targets >= 48dp.
5. R5: Full application screens in Jetpack Compose: ScanScreen, ManualInputScreen, AssistantScreen, HistoryScreen, SettingsScreen.
6. R6: Comprehensive JUnit tests for math engine, DNS config, and numeral conversions matching TEST_PLAN.md. Build verification (gradlew testDebugUnitTest, gradlew assembleDebug). Ready for ADB install on connected Samsung device and ARTEMIS testing.

Execution Guidelines:
- Decompose and orchestrate your team (workers, specialists, reviewers) using your standard workflows.
- No placeholders, no `// TODO`, no mock shortcuts in core functionality.
- Maintain `progress.md` and `BRIEFING.md` in your directory (`c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\`).
- When all phases are completed and verified with all tests passing and APK built, report your completion back to the Sentinel.
