# Handoff Report — Empirical Challenge (M2 Challenger 2)

## 1. Observation
- Target Component Under Challenge:
  - `app/src/main/java/com/rialkhan/app/domain/ocr/ReceiptOcrProcessor.kt` (lines 347–361)
  - `app/src/test/java/com/rialkhan/app/ReceiptOcrProcessorTest.kt` (lines 222–452)

- Executed Command:
  `.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ReceiptOcrProcessorTest"`

- Test Results:
  - Total Tests Executed: 19
  - Passed: 18
  - Failed: 1 (`testStress_multiAmountRanking_purchaseAdjacentToPayable`)
  - XML Report: `app/build/test-results/testDebugUnitTest/TEST-com.rialkhan.app.ReceiptOcrProcessorTest.xml`
  - Verbatim Failure Message:
    ```
    com.rialkhan.app.ReceiptOcrProcessorTest > testStress_multiAmountRanking_purchaseAdjacentToPayable FAILED
        java.lang.AssertionError: کاندیدای برتر باید مبلغ قابل پرداخت باشد حتی اگر در خط مجاور مبلغ خرید بزرگتر باشد expected:<14170000> but was:<20000000>
        at org.junit.Assert.fail(Assert.java:89)
        at org.junit.Assert.failNotEquals(Assert.java:835)
        at org.junit.Assert.assertEquals(Assert.java:647)
        at com.rialkhan.app.ReceiptOcrProcessorTest.testStress_multiAmountRanking_purchaseAdjacentToPayable(ReceiptOcrProcessorTest.kt:435)
    ```

- Verbatim Implementation Code at `ReceiptOcrProcessor.kt:347-361`:
  ```kotlin
  // ۱. بررسی مجاورت با کلیدواژه‌های مبلغ (+۴۰ امتیاز)
  for (kw in AMOUNT_KEYWORDS) {
      val foundInSameLine = currentLineText.contains(kw)
      val foundInNeighbor = prevLineText.contains(kw) || nextLineText.contains(kw)

      if (foundInSameLine || foundInNeighbor) {
          confidence += 40
          detectedLabel = kw

          // بونوس اختصاصی برای «قابل پرداخت» (+۵ امتیاز)
          if (kw.contains("قابل پرداخت")) {
              confidence += 5
          }
          break
      }
  }
  ```

- Candidate Sorting Code at `ReceiptOcrProcessor.kt:302-306`:
  ```kotlin
  val sortedCandidates = deduplicatedCandidates.sortedWith(
      compareByDescending<OcrCandidate> { it.confidence }
          .thenByDescending { if (it.label?.contains("قابل پرداخت") == true) 1 else 0 }
          .thenByDescending { it.amount }
  )
  ```

## 2. Logic Chain
1. **Sensitive Data Shielding (Card Numbers)**:
   - Evaluated 8 diverse formats: dashed (`6037-9918-1234-5678`), spaced (`6037 9918 1234 5678`), continuous (`6037991812345678`), Persian dashed/spaced/continuous (`۶۰۳۷-۹۹۱۸-۱۲۳۴-۵۶۷۸`, `۶۰۳۷ ۹۹۱۸ ۱۲۳۴ ۵۶۷۸`, `۶۰۳۷۹۹۱۸۱۲۳۴۵۶۷۸`), Arabic numerals (`٦٠٣٧ ٩٩١٨ ١٢٣٤ ٥٦٧٨`), standalone card numbers, and two-card transfer receipts.
   - Observation: `testStress_cardNumber_allFormats`, `testStress_cardNumber_standaloneNoAmount`, and `testStress_cardNumber_multipleCards` all passed. Card numbers are reliably filtered into `filteredCardNumbers` and never extracted as amounts.

2. **Date Shielding**:
   - Evaluated Shamsi slashed (`1403/07/12`), compact (`14030712`), dashed (`1403-07-12`), single-digit month (`1403/7/12`), Persian numerals (`۱۴۰۳/۰۷/۱۲`, `۱۴۰۳۰۷۱۲`), Gregorian slashed/dashed (`2024/10/03`, `2024-10-03`), standalone dates, and inline dates.
   - Observation: `testStress_dateShielding_allFormats`, `testStress_dateShielding_standaloneDateNoAmount`, and `testStress_dateShielding_sameLineAsAmount` all passed. Dates are shielded cleanly and never selected as amounts.

3. **Multi-Amount Ranking Defect**:
   - In an invoice where the purchase amount is printed on an adjacent line to the payable amount:
     ```
     مبلغ خرید: 20,000,000 ریال
     مبلغ قابل پرداخت: 14,170,000 ریال
     ```
   - When scoring line 1 (`20,000,000`), `currentLineText` has `"مبلغ خرید"`, but `nextLineText` has `"مبلغ قابل پرداخت: 14,170,000 ریال"`.
   - The loop in `ReceiptOcrProcessor.kt:347-361` iterates over `AMOUNT_KEYWORDS`, starting with `"مبلغ قابل پرداخت"`.
   - Because `foundInSameLine || foundInNeighbor` is evaluated in a single expression without giving precedence to `currentLineText`, `foundInNeighbor` evaluates to `true` on the very first keyword (`"مبلغ قابل پرداخت"`).
   - As a result, line 1 (`مبلغ خرید: 20,000,000`) is assigned `detectedLabel = "مبلغ قابل پرداخت"` and awarded the +45 bonus, achieving confidence 95.
   - Line 2 (`مبلغ قابل پرداخت: 14,170,000`) also receives confidence 95 and the `"قابل پرداخت"` label.
   - During candidate sorting (`ReceiptOcrProcessor.kt:302-306`), both candidates tie on `confidence` (95) and tie on `label.contains("قابل پرداخت")` (true). The tie-breaker falls through to `thenByDescending { it.amount }`.
   - Because `20,000,000 > 14,170,000`, the purchase amount is selected as `primaryCandidate` instead of the payable amount!
   - This directly violates TEST_PLAN.md §2.3 and the system specification requiring "مبلغ قابل پرداخت" to score highest and be selected as the primary candidate.

## 3. Caveats
- No caveats. The flaw was mathematically proven by code inspection and empirically confirmed by executing the JUnit test suite via Gradle.

## 4. Conclusion
- **Verdict: REQUEST_CHANGES**
- The OCR processing engine has passed sensitive data shielding (card numbers) and date shielding with flying colors.
- However, it contains a critical ranking bug: adjacent line keyword inheritance causes non-payable amounts (such as purchase amounts or discounts) to steal the `"مبلغ قابل پرداخت"` label and win the candidate ranking whenever their numerical value exceeds the payable amount.
- **Actionable Remediation for Worker**:
  In `ReceiptOcrProcessor.kt:347-361`, separate the keyword search into two distinct phases:
  1. Search `currentLineText` across all `AMOUNT_KEYWORDS` first. If any keyword matches on the current line, assign that keyword and do not look at neighbor lines.
  2. Only if NO keyword is found on `currentLineText`, fall back to searching `prevLineText` (or `nextLineText`) to support two-line receipts (e.g. label on line 1, number on line 2).

## 5. Verification Method
To independently verify:
```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.rialkhan.app.ReceiptOcrProcessorTest"
```
- Failing test: `com.rialkhan.app.ReceiptOcrProcessorTest > testStress_multiAmountRanking_purchaseAdjacentToPayable`
- Invalidation condition: The test passes with `BUILD SUCCESSFUL` and 19/19 passing tests once the keyword precedence in `scoreCandidate` is corrected.
