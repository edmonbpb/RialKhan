# Task Assignment: Milestone 2 Implementation Worker

Working Directory: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\worker_m2_1
Original Request: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
Scope Document: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
Test Plan: c:\Users\edmon\Desktop\rial kahn repo\TEST_PLAN.md

## Analysis Blueprints to Read:
1. `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_1\analysis.md` (Core Financial Calculation Engine & 16 Test Vectors)
2. `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_2\analysis.md` (Google ML Kit Offline OCR Pipeline & Filters)
3. `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_3\analysis.md` (Domain Test Matrix & Room Persistence Integration)

## Mandatory Integrity Warning:
DO NOT CHEAT. All implementations must be genuine. DO NOT hardcode test results, create dummy/facade implementations, or circumvent the intended task. A teamwork_preview_auditor will independently verify your work. Integrity violations WILL be detected and your work WILL be rejected.

## Tasks:
1. Update `app/build.gradle.kts` to add `testOptions { unitTests.isReturnDefaultValues = true }` under `android { ... }`.
2. Implement Models:
   - `app/src/main/java/com/rialkhan/app/data/model/ConversionResult.kt`
   - `app/src/main/java/com/rialkhan/app/data/model/OcrCandidate.kt` (including `OcrResult.kt`)
3. Implement Core Calculation Engine:
   - `app/src/main/java/com/rialkhan/app/domain/engine/PersianNumberUtil.kt` (64-bit Long precision, Rial to Toman with half-toman odd remainder handling, numberToPersianWords up to Quadrillions, digit normalization Latin/Persian/Arabic, comma formatting, robust amount parser).
4. Implement Offline ML Kit OCR Pipeline:
   - `app/src/main/java/com/rialkhan/app/domain/ocr/ReceiptOcrProcessor.kt` (ML Kit client, regex filters for 16-digit cards, dates, IBANs, multi-candidate detection, confidence scoring +40 label, +30 unit, +20 size).
5. Implement Mapper:
   - `app/src/main/java/com/rialkhan/app/data/mapper/HistoryMapper.kt`
6. Implement Full JUnit Tests:
   - `app/src/test/java/com/rialkhan/app/PersianNumberUtilTest.kt` (all 16 vectors from TEST_PLAN.md & TEST_INFRA.md + boundary and numeral tests).
   - `app/src/test/java/com/rialkhan/app/ReceiptOcrProcessorTest.kt` (card shielding, date shielding, candidate ranking).
   - `app/src/test/java/com/rialkhan/app/HistoryPersistenceIntegrationTest.kt`
7. Execute builds and tests via terminal:
   - `.\gradlew.bat :app:testDebugUnitTest`
   - `.\gradlew.bat :app:assembleDebug`
8. Write `handoff.md` with full outputs and verify passing build.
