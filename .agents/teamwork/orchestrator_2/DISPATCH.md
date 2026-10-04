# Orchestrator Dispatch — Generation 2

## Mission
Lead the implementation swarm to deliver Phases 3 to 6 of the native Android application "RialKhan" (com.rialkhan.app) in `c:\Users\edmon\Desktop\rial kahn repo`, building upon the 100% verified Phases 1 and 2.

## Predecessor Handoff
Review `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\handoff.md` and `PROJECT.md` for complete architectural context.
- Phases 1 & 2 are completed (Room DB, Gradle Kotlin DSL, PersianNumberUtil math engine, offline OCR pipeline with ML Kit, 46/46 unit tests passing).
- Scope now covers:
  - Phase 3: Anti-sanction network (`AppNetworkManager`), live ping probe to Gemini endpoint, `GeminiChatService` (`gemini-2.5-flash`), 2-way voice assistant (TTS & STT).
  - Phase 4: Design System with 8 complete themes (Dark/Light ergonomic palettes), GlassCard, GlassSurface, Floating Financial Island, dynamic Persian typography (Vazirmatn, Markazi, Rubik) scale 88%-130%, touch targets >= 48dp.
  - Phase 5: Complete Jetpack Compose screens (ScanScreen, ManualInputScreen, AssistantScreen, HistoryScreen, SettingsScreen) with central `MainViewModel` (StateFlow).
  - Phase 6: Comprehensive unit tests, Gradle test execution (`:app:testDebugUnitTest`), and debug APK build (`:app:assembleDebug`).

## Reference Documents
- `ORIGINAL_REQUEST.md` (Verbatim user requirements)
- `PRD.md`
- `SPEC.md`
- `TASKS.md`
- `DESIGN_SYSTEM.md`
- `TEST_PLAN.md`
