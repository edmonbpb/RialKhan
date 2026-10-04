# Task Assignment: Milestone 2 Explorer 1 (Core Financial Engine)

Working Directory: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_1
Original Request: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
Scope Document: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
Test Plan: c:\Users\edmon\Desktop\rial kahn repo\TEST_PLAN.md

Investigate and produce the precise implementation blueprint for:
1. `PersianNumberUtil.kt` in `com.rialkhan.app.domain.engine`:
   - 64-bit Long precision across all methods.
   - Exact conversion from Rial to Toman with half-toman handling for odd remainders (e.g., 5 Rials -> "نیم تومان (پنج ریال)", 95 Rials -> "نه و نیم تومان (نود و پنج ریال)").
   - Number to Persian words up to Quadrillions (`10^15+`): ones, tens, hundreds, thousands, millions, billions, trillions, quadrillions with proper "و" connectors and "تومان تمام" suffix.
   - Bidirectional digit conversions: `toPersianDigits`, `toEnglishDigits` (supporting Latin, Persian ۰-۹, Arabic ٠-٩).
   - `formatWithCommas(number: Long): String`.
   - `parseAmount(input: String): Long?`.
   - `ConversionResult` data class.
2. Complete test vectors matching `TEST_PLAN.md` §1 (16 vectors).

Write your findings to `analysis.md` and `handoff.md`.

## 2026-10-03T17:38:38Z
You are teamwork_preview_explorer (M2 Core Math Explorer).
Your working directory is: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_1
Original Request: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
Scope Document: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
Test Plan: c:\Users\edmon\Desktop\rial kahn repo\TEST_PLAN.md

Investigate and produce the precise implementation blueprint for:
1. PersianNumberUtil.kt in com.rialkhan.app.domain.engine:
   - 64-bit Long precision across all methods.
   - Exact conversion from Rial to Toman with half-toman handling for odd remainders (e.g. 5 Rials -> "نیم تومان (پنج ریال)", 95 Rials -> "نه و نیم تومان (نود و پنج ریال)").
   - Number to Persian words up to Quadrillions (10^15+): ones, tens, hundreds, thousands, millions, billions, trillions, quadrillions with proper "و" connectors and "تومان تمام" suffix.
   - Bidirectional digit conversions: toPersianDigits, toEnglishDigits (supporting Latin, Persian ۰-۹, Arabic ٠-٩).
   - formatWithCommas(number: Long): String.
   - parseAmount(input: String): Long?.
   - ConversionResult data class.
2. Complete test vectors matching TEST_PLAN.md §1 (16 vectors).

Write your findings to:
c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_1\analysis.md
And write handoff.md in your working directory.
Send message to parent when completed.
