# E2E & Unit Test Infrastructure: RialKhan (ریال‌خوان)

## Test Philosophy
- **Requirement-Driven**: Tests are derived strictly from `ORIGINAL_REQUEST.md` -- **measured 2026-10-15:** that file is tracked at `.agents/teamwork/ORIGINAL_REQUEST.md`, not at the repository root this sentence reads as, `TEST_PLAN.md`, `PRD.md`, and `SPEC.md`.
- **Methodology**: Systematic 4-tier approach (Category-Partition, Boundary Value Analysis, Pairwise Combinatorial, and Real-World Workload Testing).
- **Execution**: Local JVM unit tests executed via `./gradlew :app:testDebugUnitTest`. Zero fake mocks for mathematical precision, transparent 403 status reporting for anti-sanction ping probes.

## Feature Inventory Test Coverage Matrix
| # | Feature Area | Tier 1 (Feature) | Tier 2 (Boundary) | Tier 3 (Cross) | Tier 4 (Real-World) |
|---|--------------|:----------------:|:-----------------:|:--------------:|:-------------------:|
| 1 | `PersianNumberUtil` (Rial/Toman conversions) | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 2 | `PersianNumberUtil` (Words up to Quadrillions) | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 3 | `PersianNumberUtil` (Numeral conversions) | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 4 | `ReceiptOcrProcessor` (حذف 2026-10-19) (Card & Date filtering) | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 5 | `ReceiptOcrProcessor` (حذف 2026-10-19) (Scoring & Candidates) | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 6 | `AppNetworkManager` & DNS/Ping Resolver | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 7 | Room Database & Persistence | ≥5 cases | ≥5 cases | ✓ | ✓ |
| 8 | UI Design System & 8 Themes | ≥5 cases | ≥5 cases | ✓ | ✓ |

## Test Vectors & Acceptance Criteria
### Mathematical Test Matrix (Vectors from TEST_PLAN.md)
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
13. `12,500,000,000` Rial -> `1,250,000,000` Toman -> "یک میلیارد و دویست و پنجاه میلیون تومان تمام" (Verifies 64-bit Long)
14. `1,000,000,000,000` Rial -> `100,000,000,000` Toman -> "یکصد میلیارد تومان تمام"
15. `1,000,000,000,000,000` Rial -> `100,000,000,000,000` Toman -> "یکصد تریلیون تومان تمام"
16. `1,000,000,000,000,000,000` Rial -> `100,000,000,000,000,000` Toman -> "یکصد کادریلیون تومان تمام"

### OCR Sensitive Data Filtering Scenarios
- `6037-9918-1234-5678` (16 digits) must NEVER be parsed as transaction amount.
- `1403/07/12` (Date) must NEVER be parsed as transaction amount.
- Multi-amount receipts (خرید، تخفیف، مالیات، قابل پرداخت) must score `مبلغ قابل پرداخت` with highest confidence (+40 score weight).

### Anti-Sanction Live Ping Probe Scenarios
- HTTP 403 Response from Gemini -> Transparently status `SANCTION_BLOCKED` (Never fake green).
- HTTP 200 or 400 (Bad Request from missing key without geo-block) -> Transparently status `SUCCESS_UNBLOCKED` with measured real latency. -- **measured 2026-10-15:** the two status spellings in this section (`SANCTION_BLOCKED` above, `SUCCESS_UNBLOCKED` here) are this document's vocabulary, not identifiers the app carries: the answer the code returns is `GeminiResult` (`app/src/main/java/com/rialkhan/app/data/network/GeminiClient.kt:13` `sealed class GeminiResult`) split into `Success` and `Error`, and the sanction half is the flag `isSanctionBlocked` at `GeminiClient.kt:30`, not a status enum. Measured with grep: `SANCTION_BLOCKED` has zero hits under `app/src/main` (its only home is a test constant), and `SUCCESS_UNBLOCKED` has zero hits in all of `app/src`. The only place the literal string SANCTION_BLOCKED appears is a test constant holding the engine's own message.
