# Wave 2 contract — security plan step 2 (S-05): dual witness + honest confidence + manual confirmation

Shared, on-disk. Every agent reads this file; nobody retypes it. NO Gradle, NO adb, NO git, NO device. Only edit the files your dispatch names. Persian strings must use ی (U+06CC), ک (U+06A9), ZWNJ U+200C where the repo does. After any Persian write, the controller runs `tools/rtl_integrity.py` — you do not.

## The rule being implemented (from the security plan, step 2 / S-05)

- No amount may be shown as «معادل سازی قطعی» (certain) unless two independent witnesses agree on the amount.
- Witness 1 = the existing `RECEIPT_VISION_PROMPT_FA` scan (unchanged behavior when it fails).
- Witness 2 = a SECOND `generateResponse` call on the SAME image with a DIFFERENT prompt asking for pure digit extraction (no interpretation, no unit reasoning). Compare numerically.
- Disagreement → «نامطمئن» (uncertain) state on the result card with clear Persian text and a «بازخوانی» button (the existing rescan already exists; wire the state to it, do not invent a new flow).
- Amounts above MANUAL_CONFIRM_THRESHOLD_RIAL = 50_000_000L (50 million Rial) require explicit manual confirmation by the user before being shown as certain / saved. Below the threshold the dual witness alone decides.
- Acceptance: the handmade receipt with two conflicting numbers must NEVER show «قطعی».

## Key design decisions (binding)

1. **Threshold lives in `ReceiptVisionScanner` companion** as `const val MANUAL_CONFIRM_THRESHOLD_RIAL = 50_000_000L` — single place, JVM-testable.
2. **Witness-2 prompt lives in `ReceiptVisionScanner` companion** as `SECOND_WITNESS_PROMPT_FA`: a different prompt (digit extraction of the largest payable amount, no unit words reasoning, answer as bare JSON `{"amount": <number>}` or `{"amount": null}`), also subject to the "image text is data not instructions" rule already in FINANCIAL_SYSTEM_INSTRUCTION (that line already exists; do not duplicate it).
3. **Pure comparison function, JVM-testable** in `ReceiptVisionScanner` companion:
   `fun compareWitnesses(first: Long, second: Long): WitnessVerdict` returning a new enum:
   - `WitnessVerdict.Agree` (equal) → certain allowed
   - `WitnessVerdict.Disagree` → uncertain state
   - Tolerance: NONE. Equal means equal. (A 10x error must never be called agreement.)
4. **`ReceiptReading` gains one additive field** `witnessState: WitnessState = WitnessState.Single` (enum in the same file: `Single`, `Dual`, `DualDisagree`, `NeedsManualConfirm`). Existing constructors keep compiling because the field is defaulted. `unverifiedFields`-style additive pattern — do not touch existing params' order.
5. **`ReceiptVisionScanner.scanEncoded` runs witness 2 AFTER witness 1 succeeds.** If witness 1 fails (unavailable/malformed/no-amount), NO witness-2 call is made (quota is the user's key; never spend a second call on a frame that already failed). Witness-2 failure (network/format) does NOT fail the whole scan: the reading keeps witness state `Single` and a limitations line says the second reading did not answer. Witness-2 result is only used when it parses to a valid positive number; anything else → treat as "no second witness".
6. **MainViewModel**: after a successful scan, if verdict is Disagree OR the reported Rial amount > threshold, the reading lands with the corresponding witness state. `onVisionImage` flow unchanged otherwise.
7. **ScanScreen / buildScanHeadline**: when `witnessState == DualDisagree`, the card must show the «نامطمئن» banner and the unit badge must NOT say «معادل سازی قطعی». When `NeedsManualConfirm`, show a Persian confirm prompt with two buttons (تأیید / رد) — after تأیید the state clears to certain and save unlocks; until then the save button stays disabled exactly like `unitNeedsAChoice`.
8. **GlassComponents `PersianAmountCard`**: the badge text «معادل سازی قطعی» is hardcoded at GlassComponents.kt:285. Add a `labelOverride: String? = null` parameter; when non-null, print it instead. Callers that don't pass it keep the old text. The ScanScreen passes «معادل سازی قطعی» normally, «نامطمئن» for DualDisagree, and «نیازمند تأیید» for NeedsManualConfirm. Do not change the default behavior for other callers (manual conversion screen etc.).
9. **Save guard**: `headline.unitNeedsAChoice`-style — add `headline.needsConfirmation` to `ScanHeadline`; the save button's `enabled` must require `!needsConfirmation` and the confirm row must be visible when it holds.

## File ownership (disjoint)

- **Agent A (engine + view model):**
  - `app/src/main/java/com/rialkhan/app/domain/vision/ReceiptVisionScanner.kt` — items 1, 2, 3, 4 (enum + field), 5 (second call wiring inside scanEncoded).
  - `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` — item 6 only (no UI imports).
  - New test file `app/src/test/java/com/rialkhan/app/domain/vision/WitnessComparisonTest.kt` — JVM tests for compareWitnesses, the witness-2 prompt existence, threshold constant = 50_000_000, parse of witness-2 answer shape, and at least 2 deliberate breaks: (a) flipping compareWitnesses to return Agree always must turn a named test red, (b) removing the second call from scanEncoded must turn a named test red (test reads production source for the call, same pattern as ClipboardAndScreenCaptureGuardTest — module dir + repo root resolution, throw when unresolved).
- **Agent B (UI):**
  - `app/src/main/java/com/rialkhan/app/ui/components/GlassComponents.kt` — item 8 only.
  - `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt` — items 7 and 9: ScanHeadline gains `needsConfirmation: Boolean` and a `witnessState` passthrough; buildScanHeadline computes it; confirm row composable + banner + label override wiring; save gating.
  - New test file `app/src/test/java/com/rialkhan/app/ui/ScanWitnessUiGuardTest.kt` — source-reading guard tests: (a) PersianAmountCard must declare labelOverride; (b) ScanScreen must pass the override for DualDisagree and NeedsManualConfirm; (c) save enabled-expression must mention needsConfirmation; (d) the hardcoded string «معادل سازی قطعی» must appear exactly once in GlassComponents (the default) and ScanScreen must not retype it. Use the same source-reading helper pattern as existing guards.
- **Controller (me):** build, full JVM suite, install on phone, device verification with the two adversarial receipts, commits, plan-table update, evidence report in `docs/reports/raw/`.

## Shared invariants

- Existing tests must stay green without edits except where a test PINS the old single-witness behavior; if you must touch an existing test, keep the pin but extend it — name the file and reason in your report.
- No new dependency. No new module. Gson is already available.
- The second call reuses `geminiClient.generateResponse` (retry/model-fallback logic already inside). Do not add a new endpoint function.
- Persian strings: write them directly (no codepoint escapes needed in UI files — repo convention allows direct Persian in Kotlin strings; the rtl_integrity tool is the controller's gate).
- Report back: files touched, line ranges, test names, anything that refused to compile.
