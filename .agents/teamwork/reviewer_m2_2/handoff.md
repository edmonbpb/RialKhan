# Handoff Report — Milestone 2 Reviewer 2 (OCR Pipeline & Persistence Mapper)

## 1. Observation

### 1.1 Source Code Inspection
- **`app/src/main/java/com/rialkhan/app/domain/ocr/ReceiptOcrProcessor.kt`**:
  - Sensitive data shielding regexes defined at lines 35–42:
    - Card numbers: `CARD_NUMBER_REGEX = Regex("""(?:\b|(?<=\D))(?:\d{4}[-\s]?){3}\d{4}(?=\D|$)""")`
    - Slashed dates: `DATE_SLASH_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{2}[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])(?=\D|$)""")`
    - Compact 8-digit dates: `DATE_COMPACT_REGEX = Regex("""(?:\b|(?<=\D))1[34]\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])(?=\D|$)""")`
    - Gregorian dates: `DATE_GREGORIAN_REGEX = Regex("""(?:\b|(?<=\D))20\d{2}[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12]\d|3[01])(?=\D|$)""")`
    - IBANs: `IBAN_REGEX = Regex("""(?i)(?:\b|(?<=\D))IR\s*(?:\d[-\s]?){24}(?=\D|$)""")`
    - Tracking/Terminal/RRN codes: `TRACKING_LINE_REGEX` covers Persian and English transaction identifiers (`شماره پیگیری`, `کد پیگیری`, `شماره ارجاع`, `RRN`, `STAN`, `Trace`, `Ref`, `شماره پایانه`, `Terminal`, `Merchant`, `شماره فاکتور`).
  - Shielding phase (lines 183–228) replaces matches with padded tokens (`[CARD_SHIELDED]`, `[DATE_SHIELDED]`, `[IBAN_SHIELDED]`, `[TRACKING_SHIELDED]`), preventing false-positive amount extractions while capturing them into audit lists (`filteredCardNumbers`, `filteredDates`, `filteredIbans`, `filteredTrackingCodes`).
  - Confidence scoring heuristics (lines 336–386):
    - Base confidence: 10
    - Amount keywords in line or immediate neighbors (+40), with bonus for "قابل پرداخت" (+5)
    - Currency units in neighborhood (+30)
    - Bounding box height exceeding median or area exceeding median (+20)
    - 3-digit comma formatted number (+10)
    - Total clamped via `.coerceIn(0, 100)`
  - Candidate deduplication and ranking (lines 293–309):
    - Deduplicates identical amounts, retaining candidate with highest confidence.
    - Sorts by confidence descending, preference for "قابل پرداخت", then amount descending.
    - Allocates `primaryCandidate`, `alternatives` (top list excluding primary), and `allCandidates`.
  - Offline JVM test decoupling: Lazy initialization of `TextRecognizer` via `getRecognizer()` ensures calling `processText(rawText)` does not invoke native Google ML Kit binaries, allowing local test execution without mocks or Android emulators.

- **`app/src/main/java/com/rialkhan/app/data/model/OcrCandidate.kt` & `OcrResult.kt`**:
  - `OcrCandidate` carries `amount: Long`, `formattedText: String`, `confidence: Int`, `boundingBox: Rect?`, `label: String?`, `currencyUnit: String?`.
  - `OcrResult` encapsulates `primaryCandidate`, `alternatives`, `allCandidates`, `rawText`, and all 4 filtered sensitive data lists, with convenience property `hasAmount = primaryCandidate != null`.

- **`app/src/main/java/com/rialkhan/app/data/mapper/HistoryMapper.kt`**:
  - `fromConversionResult`: Maps `ConversionResult` to `HistoryItemEntity` (`type = TYPE_MANUAL`, `id = 0L`, auto-timestamp).
  - `fromOcrCandidate`: Converts `candidate.amount` via `PersianNumberUtil.convertRialToToman(candidate.amount)`, mapping to `HistoryItemEntity` (`type = TYPE_SCAN`, `notes = candidate.label`).
  - `toConversionResult`: Reconstitutes domain `ConversionResult` from `HistoryItemEntity.rialAmount`.
  - Extension functions provided for clean Kotlin DSL usage (`toHistoryItemEntity`, `toConversionResult`).

### 1.2 Automated Test Execution
- Executed command:
  ```powershell
  .\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ReceiptOcrProcessorTest" --tests "com.rialkhan.app.HistoryPersistenceIntegrationTest"
  ```
- Result: Exit code 0, `BUILD SUCCESSFUL in 2m 17s` (26 actionable tasks: 1 executed, 25 up-to-date).
- Test result files inspected:
  - `app/build/test-results/testDebugUnitTest/TEST-com.rialkhan.app.ReceiptOcrProcessorTest.xml`:
    - `tests="9" skipped="0" failures="0" errors="0"`
    - Passed tests:
      1. `testTrackingAndTerminalShielding`
      2. `testScenario2_2_dateShielding_slashedDate`
      3. `testScenario2_1_cardNumberShielding`
      4. `testNoiseReceipt_noAmountFound`
      5. `testIbanShielding`
      6. `testScenario2_2_dateShielding_compactEightDigits`
      7. `testStaticHelperFunctions`
      8. `testScenario2_1_persianDigitsCardShielding`
      9. `testScenario2_3_multiCandidateInvoiceRanking`
  - `app/build/test-results/testDebugUnitTest/TEST-com.rialkhan.app.HistoryPersistenceIntegrationTest.xml`:
    - `tests="3" skipped="0" failures="0" errors="0"`
    - Passed tests:
      1. `testDirectMapperMethods`
      2. `testConversionResultToHistoryItemEntity_mapping`
      3. `testOcrCandidateToHistoryItemEntity_mapping`
  - Full suite check:
    `.\gradlew.bat :app:testDebugUnitTest` executed: 46 total tests across 4 suites (`PersianNumberUtilTest`: 27, `ReceiptOcrProcessorTest`: 9, `HistoryPersistenceIntegrationTest`: 3, `RoomDatabaseSanityTest`: 7), 100% passed.

---

## 2. Logic Chain

1. **Integrity Violation Analysis**:
   - Source code in `ReceiptOcrProcessor.kt`, `HistoryMapper.kt`, `OcrCandidate.kt`, and `OcrResult.kt` was audited line by line.
   - No hardcoded test responses or facade bypasses were detected.
   - Algorithms operate dynamically using regex engines and arithmetic routines.
   - Independent test execution on host JVM produced verifiable test results.
   - **Conclusion on integrity**: Zero integrity violations found.

2. **Adversarial Stress Testing & Robustness**:
   - **ReDoS Safety**: All regexes use bounded quantifiers and fixed repetitions (`\d{4}`, `{3}`, `{24}`, etc.). No exponential catastrophic backtracking states exist.
   - **Number Parsing & Overflow**: Amount extraction uses `.toLongOrNull()` on sanitized digit strings bounded up to 15 digits (`RAW_AMOUNT_REGEX = \d{4,15}`), safely below `Long.MAX_VALUE` (19 digits).
   - **Boundary & Noise Handling**: Malformed inputs, missing amounts, empty strings, and noise receipts gracefully return empty candidate lists with `primaryCandidate = null` and `hasAmount = false` without throwing exceptions.
   - **Bounding Box Safety in Non-Graphic Environments**: Median height and area calculations filter out null or non-positive boxes. In JVM unit tests where bounding boxes are null, the heuristic safely skips size bonuses without NPE or division-by-zero errors.
   - **Candidate Disambiguation**: In multi-amount invoices (Scenario 2.3), the processor reliably prioritizes "قابل پرداخت" while placing all other line-item amounts in `alternatives`.

3. **Domain-to-Persistence Mapping**:
   - `HistoryMapper` provides clean, bidirectional conversion between domain models and Room database entities.
   - ID generation is correctly set to `0L` for Room's auto-generated primary key.
   - Types and nullability conform strictly to `HistoryItemEntity` schema.

---

## 3. Caveats

- **Receipt Currency Unit in OCR**: Standard Iranian banking POS slips are legally mandated to operate in Rials (`ریال`). In rare instances where an invoice specifies `تومان` rather than `ریال`, `HistoryMapper.fromOcrCandidate` treats `candidate.amount` as Rials (i.e. Toman = amount / 10). This is expected for bank receipts, and for invoices the Milestone 5 UI layer (`ScanScreen`) will allow user verification/confirmation before saving to Room.
- **Physical Camera Frame Capture**: Verified on JVM test pipeline with simulated and string text; live camera frame performance and lighting variations will be validated during M6 device testing.

---

## 4. Conclusion

**Verdict: APPROVE**

The Milestone 2 OCR Pipeline (`ReceiptOcrProcessor.kt`, `OcrCandidate.kt`, `OcrResult.kt`) and Persistence Mapper (`HistoryMapper.kt`) fully satisfy all requirements from `ORIGINAL_REQUEST.md`, `PROJECT.md`, `SPEC.md`, and `TEST_PLAN.md §2`. The code is genuine, cleanly structured, resilient against adversarial edge cases, and completely free of integrity violations. All unit and integration tests pass with 100% success.

---

## 5. Verification Method

To independently verify the test executions and build artifacts:

```powershell
# 1. Run specific Milestone 2 OCR and Persistence tests
.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ReceiptOcrProcessorTest" --tests "com.rialkhan.app.HistoryPersistenceIntegrationTest"

# 2. Run the entire unit test suite
.\gradlew.bat :app:testDebugUnitTest

# 3. Inspect XML test reports
Get-Content "app/build/test-results/testDebugUnitTest/TEST-com.rialkhan.app.ReceiptOcrProcessorTest.xml"
Get-Content "app/build/test-results/testDebugUnitTest/TEST-com.rialkhan.app.HistoryPersistenceIntegrationTest.xml"
```

**Invalidation conditions**:
- Any test failure or error in `ReceiptOcrProcessorTest` or `HistoryPersistenceIntegrationTest`.
- Failure to shield 16-digit cards, dates, IBANs, or tracking codes.
- Extraction of null primary candidate when a valid receipt amount exists.
