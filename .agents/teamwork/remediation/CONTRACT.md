# Remediation round (B-91, B-71, B-39/B-58, docs, release, device) — Team Contract

Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder` — branch `master`, base commit `7cccce1`
(working tree clean at dispatch time). Every implementer reads THIS file first; the dispatch prompt
only names the task number and the files it owns. Do not retype requirements into prompts.

## The owner's remediation prompt (source of truth, verbatim)

```markdown
روی مخزن `C:\Users\edmon\Desktop\rial kahn repo-qoder` (در ادامهٔ کامیت `7cccce1` روی شاخهٔ `master`) فقط اصلاحات دقیقِ زیر را با **TDD واقعی** انجام بده، **هیچ گامی را رد نکن**، و در پایان برای هر ادعا خروجی واقعی دستورها را نشان بده:

### ۱. اصلاح `B-91` و `B-71` در `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt`
1. **فارسی‌سازی تمیزِ `trackingCode` (`B-91`):**
   - تغییرات فعلی خطوط `806-808` را که روی هر سه فیلد `persianDigits((... ?: "").toString())` گذاشته اصلاح کن:
   - `storeName` و `dateTime` را بدون تغییرِ ناخواستهٔ کاما و بدون تبدیل اضافی نمایش بده (فقط اگر `null`/خالی نبودند، همان مقدار خام را به `MetaRow` بده؛ توجه: `persianDigits` کاما را هم به `٬` تغییر می‌دهد که برای نام فروشگاه مناسب نیست).
   - فقط `receipt.trackingCode` را (با یک تابع خالصِ قابل تستِ JVM، مثلاً استفاده از `PersianNumberUtil.toPersianDigits`) به ارقام فارسی تبدیل کن (در صورت `null` یا خالی بودن چیزی نشان نده).
2. **اصلاح کاملِ `B-71` برای `WitnessState.Single`:**
   - نگه داشتنِ `WitnessState.Single` درون `needsConfirmation` در `buildScanHeadline` (`L1166-L1172`) درست است، اما دو باگِ فعلی را حتماً برطرف کن:
     - در `PersianAmountCard(..., labelOverride = ...)` (`L788-L792`)، برای `WitnessState.Single` نشانِ **«قطعی» (`null`)** نمایش نده؛ از `WitnessConfirmBadgeFa` («نیازمند تأیید») استفاده کن.
     - در `AmountConfirmRow` (`L794-L795` و `L917-L925`)، به‌جای چاپ پیام ثابتِ `AmountConfirmQuestionFa` («این مبلغ از ۵۰ میلیون ریال بیشتر است...»)، پیام دقیقِ متناسب با `witnessState` نمایش بده: برای `WitnessState.Single` بنویس که شاهد دوم مبلغ را تأیید نکرده و کاربر خودش درستی مبلغ را تأیید کند، و پیام بالای ۵۰ میلیون فقط برای `WitnessState.NeedsManualConfirm` (و حالت مربوطه) نشان داده شود.
3. **تست واحد (`ScanWitnessUiGuardTest.kt` و تست جدید/مرتبط):**
   - تست‌های واحد بنویس که قبل از اصلاح fail شوند و بعد از اصلاح pass شوند (شامل `trackingCode` فارسی، `Single -> needsConfirmation == true`، برچسب کارت ≠ «قطعی» برای `Single`، و تمایز پیام بالای ۵۰ میلیون از پیام تک‌شاهد).

### ۲. پیاده‌سازی واقعی فیلتر نویز و اطمینان در `app/src/main/java/com/rialkhan/app/util/SpeechHelper.kt` (`B-39` / `B-58`)
- این گام را به بهانهٔ «از قبل پیاده‌سازی شده» **رد نکن**؛ الان `transcriptionRejection` (`L645`) فقط `engineErrorCode` و رشتهٔ خالی را چک می‌کند و هیچ فیلتری برای نویز/اطمینان ندارد.
1. در `transcriptFlow` (`L290-L330`):
   - بیشینهٔ `rmsdB` جلسه را از `onRmsChanged` ثبت کن (`peakRmsDb`).
   - آرایهٔ `SpeechRecognizer.CONFIDENCE_SCORES` را از `Bundle` خروجی `onResults` استخراج کن.
2. یک منطق خالصِ قابل تست روی JVM (در `transcriptionRejection` یا تابع جدید) بنویس که:
   - اگر `confidenceScore` توسط موتور گزارش شده و زیر آستانه است (مثلاً `< 0.45f`)، نتیجه را به‌عنوان `LowConfidenceOrNoise` رد کند.
   - اگر `peakRmsDb` در طول جلسه ثبت شده و بسیار پایین (در حد نویز/سکوت محیط، بدون هیچ اوج گفتار) بوده، نتیجه را رد کند.
   - وقتی دستگاه `CONFIDENCE_SCORES` یا RMS گزارش نکرد (`null`)، گفتار کوتاه و معتبرِ فارسی را بی‌جهت مسدود نکند.
   - پیام فارسیِ واضح (مطابق قوانین RTL، بدون `ي`/`ك`/`ة`) در `VoiceInputException` برگرداند.
3. `app/src/test/java/com/rialkhan/app/util/VoiceRoomNoiseAndLanguagePackExitTest.kt` را متناسب با این رفتار جدید به‌روز کن و تست‌های مثبت/منفی برای آن اضافه کن.

### ۳. پاک‌سازی کاملِ `TEST_INFRA.md` و `PROJECT.md`
- فقط چند خط به آخر فایل نچسبان؛ بخش‌های منسوخ و غلط را **کامل حذف یا جایگزین کن**:
  - حذف ارجاعات کهنه به `ReceiptOcrProcessor`، `Offline ML Kit OCR Pipeline`، `ReceiptOcrProcessorTest.kt`، `AntiSanctionDns`، `CustomServerDns.kt`، `GeminiChatService.kt`، جدول `Custom UDP/TCP DNS Resolver`، و نام‌های منسوخ `SANCTION_BLOCKED` / `SUCCESS_UNBLOCKED` و مسیر اشتباه `ORIGINAL_REQUEST.md` در ریشه.
  - مستندسازی دقیق ساختار امروز: `CloudFeatures.ENABLED = false` (پشتیبان محلی `.rkb`)، `ReceiptVisionScanner` آنلاین (Gemini + شاهد دوگانه) و موتور آفلاین Gemma با `LiteRT-LM` (`app/src/main/java/com/rialkhan/app/domain/offline/`, `data/offline/`), `SpeechHelper`, نسخهٔ واقعی Kotlin/SDK و وضعیت واقعی تست‌ها.
  - در صورت نیاز `tools/doc_name_known.txt` و `tools/doc_citation_known.txt` را تمیز کن تا `python tools/live_counts.py` بدون خطا سبز بماند.

### ۴. تأییدها، ری‌بیلد ریلیز امضاشده و کامیت
1. اجرای کامل و تأیید:
   - `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` → باید `0 finding(s)` بدهد.
   - `.\gradlew.bat :app:testDebugUnitTest --rerun --offline --no-configuration-cache` → صفر شکست.
   - `python tools/live_counts.py` → `rc=0` روی هر ۷ گیت.
2. **ری‌بیلد `app-release.apk` و `app-release.aab` امضاشده** با استفاده از کی‌استور موجود در `C:\Users\edmon\Desktop\rial-kahn-keystore\rialkhan-upload.jks` و `credentials.env` (بدون چاپ کردن پسوردها در خروجی):
   - `.\gradlew.bat :app:assembleRelease :app:bundleRelease --offline --no-configuration-cache`
   - تأیید امضا با `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`
   - تأیید نبود کلید API در خروجی با `python tools/dex_key_scan.py app/build/outputs/apk/release/app-release.apk` (`key_occurrences=0`).
3. ثبت کامیت‌های تمیز روی `master` و بررسی `git status -s` (باید کاملاً تمیز باشد).

### ۵. تست روی گوشی واقعی (`R58X30GS9QJ` / `SM_A155F`) — فقط با بررسی اتصال ADB
- ابتدا `adb devices -l` بگیر. **هرگز** به سریال `6517e41c` دست نزن.
- اگر `R58X30GS9QJ` متصل نبود، اجرای بخش دستگاهی را مسدود اعلام کن و از کاربر بخواه گوشی را وصل کند (دستگاه را به خودی خود جعل یا با امولاتور جایگزین نکن).
- اگر `R58X30GS9QJ` متصل بود:
  1. **قبل از هر کاری** فایل‌های `rialkhan.db`، `rialkhan.db-wal` و `rialkhan.db-shm` را از گوشی بکاپ بگیر.
  2. تست‌های `androidTest` منطبق با `CloudFeatures.ENABLED = false` را با `adb -s R58X30GS9QJ shell am instrument` اجرا کن (هرگز `:app:connectedDebugAndroidTest` نزن).
  3. نسخهٔ جدیدِ امضاشدهٔ `app-release.apk` را نصب و موارد `B-91`، `B-71`، فیلتر نویز `SpeechHelper` (و بررسی مقادیر واقعی `RMS`/`CONFIDENCE_SCORES` در `logcat`) و اسکن آفلاین **Gemma (`LiteRT-LM`)** را تست و نتیجهٔ واقعی را گزارش کن.
```

Sections 4 and 5 belong to the controller only (build, gates, commits, adb, device).

## Rules for every implementer (mandatory)

1. Edit ONLY the files listed under "Your task". Do not create or modify anything else.
2. Do NOT run Gradle/gradlew, do NOT run adb, do NOT run any git command (no commit, add, stash,
   checkout). The controller builds, runs JVM tests, proves red/green, and commits.
3. Do NOT touch: the scan lane (Gemini online / Gemma offline / dual-witness routing in
   `ReceiptVisionScanner.kt`, `MainViewModel.kt`), the live-voice lane beyond the functions named in
   Task B, `LockScreen` / `AppLockManager` / biometric code, `app/build.gradle.kts`,
   `gradle/libs.versions.toml`, `app/proguard-rules.pro`, `SettingsScreen.kt`, `MainActivity.kt`.
4. Persian copy: RTL rules apply. NEVER use Arabic `ي` (U+064A), `ك` (U+0643), `ة` (U+0629); use
   Persian `ی` (U+06CC), `ک` (U+06A9), `ه` (U+0647). The controller runs
   `python tools/rtl_integrity.py app/src/main/java/com/rialkhan/app/` (must be 0 findings).
   In test files do NOT type Persian literals when avoidable: use `\uXXXX` escapes or compare against
   production constants (house style in `VoiceRoomNoiseAndLanguagePackExitTest.kt`).
5. Never put `File.kt:123` line pointers in comments or docs — name symbols/files only.
6. Keep existing comments/strings intact unless the task says to change them. Keep edits focused,
   match the file's existing Kotlin style, preserve UTF-8 and existing line endings.
7. Final report (short): files changed, symbols added/changed, exact test names added, anything you
   could not do. The controller verifies against disk; your report is intent, not evidence.

## File ownership (disjoint across tasks)

| Task | Owns (create/modify) | Commit message (controller) |
|---|---|---|
| A | `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt`, `app/src/test/java/com/rialkhan/app/ui/ScanWitnessRemediationTest.kt` (new) | `fix(scan): Persian-digit tracking code and full single-witness confirmation (B-91, B-71)` |
| A4 | `app/src/test/java/com/rialkhan/app/PersianGroupingSeparatorTest.kt` (follow-up, see below) | `test(scan): pin the one digit-map call the tracking-code row is allowed` |
| B | `app/src/main/java/com/rialkhan/app/util/SpeechHelper.kt`, `app/src/test/java/com/rialkhan/app/util/VoiceRoomNoiseAndLanguagePackExitTest.kt` | `fix(voice): refuse low-confidence and noise-floor results with a visible message (B-39, B-58)` |
| C | `TEST_INFRA.md`, `PROJECT.md`, `tools/doc_name_known.txt` | `docs: rewrite project and test-infra docs to today's tree` |

Existing file of Task A's neighbour `ScanWitnessUiGuardTest.kt` is NOT edited by Task A: its existing
cases must stay green against the new `ScanScreen.kt`. New Task A tests go in the new file
`ScanWitnessRemediationTest.kt` (package `com.rialkhan.app.ui`).

## Task A — exact design (`ScanScreen.kt`, package `com.rialkhan.app.ui.screens`)

A1. `trackingCode` (B-91)
- Remove the `import com.rialkhan.app.ui.components.persianDigits` line if present; `PersianNumberUtil`
  is already imported at the top of the file.
- Add a top-level pure function (accessible to JVM tests; `internal`):
  ```kotlin
  /**
   * B-91 — the tracking code is the one metadata field shown in Persian digits. Only digits are
   * mapped (punctuation such as commas and hyphens is left untouched); blank or absent codes
   * show nothing at all.
   */
  internal fun trackingCodeDisplayFa(trackingCode: String?): String? =
      trackingCode?.takeIf { it.isNotBlank() }?.let { PersianNumberUtil.toPersianDigits(it) }
  ```
- In the `reading?.let { receipt -> ... }` block inside `VisionOutcome`, the three rows become:
  ```kotlin
  MetaRow(StoreLabelFa, receipt.storeName)
  MetaRow(TrackingLabelFa, trackingCodeDisplayFa(receipt.trackingCode))
  MetaRow(DateTimeLabelFa, receipt.dateTime)
  ```
  (`MetaRow` already returns early for `null`/blank, so `storeName`/`dateTime` show raw only when
  non-blank. In the state at base commit `7cccce1` these lines are already `MetaRow(StoreLabelFa,
  receipt.storeName)` / `MetaRow(TrackingLabelFa, receipt.trackingCode)` /
  `MetaRow(DateTimeLabelFa, receipt.dateTime)`; the "806-808 persianDigits" edit the prompt refers to
  was reverted before dispatch — do not reintroduce `persianDigits` anywhere in the file.)

A2. `WitnessState.Single` (B-71)
- `labelOverride` when in `VisionOutcome` keeps four branches (existing tests pin the first two
  arrow forms, so do NOT merge branches):
  ```kotlin
  labelOverride = when (amount.witnessState) {
      WitnessState.DualDisagree -> WitnessDisagreeBadgeFa
      WitnessState.NeedsManualConfirm -> WitnessConfirmBadgeFa
      WitnessState.Single -> WitnessConfirmBadgeFa
      else -> null
  },
  ```
- `buildScanHeadline` keeps `reading.witnessState == WitnessState.Single` inside `needsConfirmation`
  exactly as at `7cccce1` (do not remove any of the three states or `&& !amountConfirmed`).
- Add a top-level pure function:
  ```kotlin
  /**
   * B-71 — the question the manual-confirm row asks. The 50-million threshold sentence is true
   * only for a reading above the threshold; a lone reading asks the user to stand in for the
   * missing second witness.
   */
  internal fun amountConfirmQuestionFa(witnessState: WitnessState): String = when (witnessState) {
      WitnessState.Single -> SingleWitnessConfirmQuestionFa
      else -> AmountConfirmQuestionFa
  }
  ```
- New private constant next to `AmountConfirmQuestionFa` (Persian ی/ک/ه only):
  ```kotlin
  private const val SingleWitnessConfirmQuestionFa =
      "شاهد دوم این مبلغ را تأیید نکرد؛ لطفاً درستی این مبلغ را خودتان تأیید کنید."
  ```
- `AmountConfirmRow` becomes:
  ```kotlin
  @Composable
  private fun AmountConfirmRow(
      onConfirm: () -> Unit,
      onReject: () -> Unit,
      witnessState: WitnessState,
  ) {
      val palette = LocalThemeColors.current
      ...
      NoticeBanner(text = amountConfirmQuestionFa(witnessState), tone = NoticeTone.Warn)
  ```
  (keep the two buttons and their labels unchanged) and the call site in `VisionOutcome` passes
  `witnessState = amount.witnessState`. Update the KDoc of `AmountConfirmRow` so it no longer says
  the question is always the 50-million one.

A3. `ScanWitnessRemediationTest.kt` (package `com.rialkhan.app.ui`, JUnit4, JVM pure, no Robolectric;
house style: read production source from `src/main/java/com/rialkhan/app/...` with module/root
fallback, strip comment lines before slicing, assert a signature occurs exactly once before slicing).
Required cases:
1. `trackingCodeDisplayFa` maps digits only: `"6966"` -> `"\u06f6\u06f9\u06f6\u06f6"`;
   `"12,345"` -> `"\u06f1\u06f2,\u06f3\u06f4\u06f5"` (ASCII comma survives); `"A-6966"` ->
   `"A-\u06f6\u06f9\u06f6\u06f6"`; `null`/`""`/`"   "` -> `null`.
2. Source guard on `ScanScreen.kt` (comments stripped): exactly one `MetaRow(StoreLabelFa, receipt.storeName)`,
   one `MetaRow(DateTimeLabelFa, receipt.dateTime)`, one
   `MetaRow(TrackingLabelFa, trackingCodeDisplayFa(receipt.trackingCode))`; zero occurrences of
   `persianDigits(` and zero occurrences of `toPersianDigits(` outside the definition body of
   `trackingCodeDisplayFa` (i.e. the raw store/date rows are never routed through a digit converter).
3. Source guard on the badge: `WitnessState.Single -> WitnessConfirmBadgeFa` occurs exactly once; slice
   the `labelOverride = when (amount.witnessState)` expression and assert it names all three states
   (`WitnessState.DualDisagree ->`, `WitnessState.NeedsManualConfirm ->`, `WitnessState.Single ->`)
   and that none of them maps to `null`.
4. Behaviour of `amountConfirmQuestionFa`: Single differs from NeedsManualConfirm; NeedsManualConfirm
   and DualDisagree give the same (threshold) sentence; every `WitnessState` entry gives a non-blank
   string with no Arabic `ي`/`ك`/`ة` and no doubled spaces.
5. Source guard that `AmountConfirmRow` takes `witnessState: WitnessState` and its `NoticeBanner`
   text is `amountConfirmQuestionFa(witnessState)` (not the bare constant), and the call site passes
   `witnessState = amount.witnessState`.
6. Source guard on `buildScanHeadline`: the `needsConfirmation` expression contains
   `reading.witnessState == WitnessState.Single`, `== WitnessState.NeedsManualConfirm`,
   `== WitnessState.DualDisagree` and `&& !amountConfirmed`.

TDD evidence (controller): run this new test class against the base-commit `ScanScreen.kt` -> red
(at least the tracking-code, badge and question cases fail), then against Task A's file -> green.

## Task A4 — `PersianGroupingSeparatorTest.kt` follow-up

After Task A landed, `PersianGroupingSeparatorTest.noDisplaySourceRestatesTheGroupingRule` went red:
`ui/screens/ScanScreen.kt -> names [toPersianDigits(]`. That gate deliberately bans naming
`toPersianDigits(` outside `domain/engine/PersianNumberUtil.kt` and `ui/components/UiKit.kt`, and its
documented exemption mechanism is `PINNED_CALLS` (by relative path and exact call text) — the existing
entry is `"ui/screens/ManualInputScreen.kt" to listOf("PersianNumberUtil.toPersianDigits(inputText)")`.
The owner's remediation prompt explicitly asks for `PersianNumberUtil.toPersianDigits` on the tracking
code (digits only, commas and hyphens untouched — `UiKit.persianDigits` would rewrite commas, so the
funnel is not the right one here).

Exact change (only this file): add to `PINNED_CALLS`:
```kotlin
"ui/screens/ScanScreen.kt" to listOf("PersianNumberUtil.toPersianDigits(it)"),
```
with a KDoc comment above it (same style as the ManualInputScreen entry) saying: B-91 — the tracking
code row's `trackingCodeDisplayFa` is the one place ScanScreen maps digits without grouping; a tracking
code is not a money figure and its punctuation (commas, hyphens) must survive, which
`UiKit.persianDigits` would rewrite; any other `toPersianDigits(` in that file is still an offender.
Do not weaken `BANNED_NAMES`, `OWNED_PATHS`, the walk, or any other case.

## Task B — exact design (`SpeechHelper.kt`, package `com.rialkhan.app.util`)

B1. `transcriptFlow` (inside `SpeechHelper`)
- Add `var peakRmsDb: Float? = null` beside `engineReportedError`.
- `onRmsChanged(rmsdB: Float)` records the session maximum before the existing `onLevel(...)` line:
  ```kotlin
  if (peakRmsDb == null || rmsdB > peakRmsDb!!) peakRmsDb = rmsdB
  ```
- `onResults(results: Bundle?)` extracts the first score with `Bundle.getFloatArray` (NOT
  `getFloatArrayList`, which does not exist on `Bundle`):
  ```kotlin
  val confidenceScore = results
      ?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
      ?.firstOrNull()
      ?.takeUnless { it.isNaN() }
  ```
  and calls `transcriptionRejection(words, engineReportedError, confidenceScore, peakRmsDb)`.
  Keep the existing `when` structure, `trySend(PersianNumberUtil.toEnglishDigits(words))`, `close()`,
  and the `VoiceInputException(transcriptionRejectionMessageFa(rejection))` branch byte-identical in
  shape so `VoiceRoomNoiseAndLanguagePackExitTest.theRecogniserCallbackHandsItsResultToTheGate` stays
  green.

B2. Pure refusal logic (top level in `SpeechHelper.kt`)
- `enum class TranscriptionRejection { NothingRecognised, EngineRefused, LowConfidenceOrNoise }`
- Constants (documented as provisional, calibrated on the owner's handset in the remediation step 5):
  ```kotlin
  /** Below this engine-reported confidence the result is treated as noise. Provisional (0.45). */
  internal const val MinimumConfidenceScore = 0.45f
  /**
   * The recogniser reports roughly -2..10 dB (see onRmsChanged). A session whose loudest frame
   * never rose above 0 dB never carried a speech peak. Provisional; only applied when at least
   * one onRmsChanged callback arrived.
   */
  internal const val MinimumPeakRmsDb = 0f
  ```
- Signature with defaulted metadata so existing 2-argument callers/tests keep compiling:
  ```kotlin
  fun transcriptionRejection(
      rawTranscript: String?,
      engineErrorCode: Int?,
      confidenceScore: Float? = null,
      peakRmsDb: Float? = null,
  ): TranscriptionRejection? = when {
      engineErrorCode != null -> TranscriptionRejection.EngineRefused
      rawTranscript.isNullOrBlank() -> TranscriptionRejection.NothingRecognised
      confidenceScore != null && confidenceScore < MinimumConfidenceScore ->
          TranscriptionRejection.LowConfidenceOrNoise
      peakRmsDb != null && peakRmsDb < MinimumPeakRmsDb ->
          TranscriptionRejection.LowConfidenceOrNoise
      else -> null
  }
  ```
- Rewrite the KDoc block above `enum class TranscriptionRejection` (it currently says no confidence
  threshold is applied); describe the real rule and that the two constants are provisional pending
  handset calibration.
- New message constant + branch:
  ```kotlin
  internal const val LowConfidenceOrNoiseFa = "صدا با اطمینان کافی شنیده نشد یا نویز محیط بود؛"
  ```
  in `transcriptionRejectionMessageFa`:
  `TranscriptionRejection.LowConfidenceOrNoise -> "$LowConfidenceOrNoiseFa $NothingReachedConversationFa."`
  (must satisfy the existing hazard test: Arabic script only, no digits, ≤160 codepoints, contains
  «چیزی به گفتگو فرستاده نشد», no «عرب», no «پرسیدید», no double spaces).

B3. `VoiceRoomNoiseAndLanguagePackExitTest.kt` updates
- Update the file KDoc paragraph ("No confidence threshold is asserted here and none is set in
  production") to the new truth.
- Update `onlyTheTwoMeasuredCasesAreRefusals` so the enum list is the three entries
  (`NothingRecognised`, `EngineRefused`, `LowConfidenceOrNoise`) — rename the case if you like — and
  keep the 1..40 loop with `transcriptionRejection("word ".repeat(count).trim(), null)` = 0 refused
  (metadata absent never gates content).
- Add cases:
  - confidence reported below `MinimumConfidenceScore` (e.g. 0.2f, 0.44f) with real words ->
    `LowConfidenceOrNoise`; at/above (0.45f, 0.9f, 1f) -> `null`.
  - `peakRmsDb` reported below `MinimumPeakRmsDb` (e.g. -2f, -0.1f) -> `LowConfidenceOrNoise`; at/above
    (0f, 3f) -> `null`.
  - metadata absent (`null`, `null`) -> `null` for short valid Persian/numeric fragments (reuse the
    existing fixtures).
  - order: engine error with low confidence -> `EngineRefused`; blank transcript with low confidence
    -> `NothingRecognised`.
  - both gates: low confidence + healthy peak -> refused; healthy confidence + low peak -> refused.
  - new message differs from the other two, contains the nothing-sent clause, starts with
    `LowConfidenceOrNoiseFa`, and `TranscriptionRejection.entries` wording is covered by the existing
    `everyRefusalSaysInWordsThatNothingWasSent` / `everyNewUserFacingStringIsPersianScriptOnly` cases.
  - source guard: the `onResults` body contains `SpeechRecognizer.CONFIDENCE_SCORES`,
    `getFloatArray(` and `transcriptionRejection(words, engineReportedError, confidenceScore, peakRmsDb)`;
    the `onRmsChanged` body assigns `peakRmsDb`; `SpeechHelper.kt` contains no `getFloatArrayList(`.

TDD evidence (controller): new cases against base-commit `SpeechHelper.kt` -> red (compile fails on
the new enum entry is acceptable red; the enum/constant/function additions are the fix). Prefer
writing the tests so they also fail at the base commit for the right reason.

## Task C — docs rewrite (`TEST_INFRA.md`, `PROJECT.md`, `tools/doc_name_known.txt`)

Rewrite the two documents completely to describe the tree as it is on disk today; do NOT append a few
lines to the end and do NOT leave stale paragraphs. Required content:
- Remove every stale reference to: `ReceiptOcrProcessor`, "Offline ML Kit OCR Pipeline",
  `ReceiptOcrProcessorTest.kt`, `AntiSanctionDns`, `CustomServerDns.kt`, `GeminiChatService.kt`, the
  "Custom UDP/TCP DNS Resolver" table/row, the obsolete names `SANCTION_BLOCKED` /
  `SUCCESS_UNBLOCKED`, the wrong root path `ORIGINAL_REQUEST.md` (the file lives at
  `.agents/teamwork/ORIGINAL_REQUEST.md`), `PingStatus` with those spellings, `DnsProvider`,
  `NetworkMode` with DNS (verify against `app/src/main` before naming anything; when unsure, do not
  name it), the old code-layout tree (which lists files that do not exist).
- Document today's structure accurately, verified by reading the tree (`rg --files app/src/main`,
  `app/build.gradle.kts`, `gradle/libs.versions.toml`):
  - single switch `CloudFeatures.ENABLED = false` → local-only app, no sign-in gate, local backup
    file `.rkb` (`BackupCard.Local`), Drive/Firebase lane disabled behind the switch (code and deps
    kept), committed plan `docs/superpowers/plans/2026-12-16-local-only-backup.md`.
  - scan: online `ReceiptVisionScanner` (Gemini + dual witness `WitnessState`/`WitnessVerdict`) and
    offline Gemma engine over `LiteRT-LM` (`domain/offline/`, `data/offline/`), `AiModeResolver` /
    `ScanEnginePreference`.
  - voice: `SpeechHelper` (`transcriptFlow`, `transcriptionRejection`, the new
    `LowConfidenceOrNoise` refusal and provisional `MinimumConfidenceScore` / `MinimumPeakRmsDb`),
    TTS + `SpeechRecognizer`.
  - real versions from `gradle/libs.versions.toml` / `app/build.gradle.kts` (Kotlin, AGP, minSdk /
    targetSdk / compileSdk, Java), not guesses.
  - current test state: run `rg -c "@Test" app/src/test`-style counts yourself from disk (do NOT run
    Gradle); state the numbers as "at the time of writing" and keep them consistent between the two
    docs. After Task A and Task B land the controller re-checks the counts; do not invent test totals
    you did not count.
  - Every backticked identifier (3+ chars, `^[A-Za-z][A-Za-z0-9_]{3,}$`) in the two docs must either
    exist as a whole word in `app/src` / build files / tools (`*.kt|*.kts|*.java|*.xml|*.py|*.gradle`)
    or be excused in `tools/doc_name_known.txt`. Prefer removing the name over adding a waiver.
  - No `File.kt:123` citations at all in these two docs.
  - Persian text inside the docs follows RTL rules (Persian ی/ک/ه).
- `tools/doc_name_known.txt`: delete only the lines for `PROJECT.md` / `TEST_INFRA.md` whose names no
  longer appear in those docs (at base: `PROJECT.md CustomServerDns`, `PROJECT.md GeminiChatService`,
  `PROJECT.md ReceiptOcrProcessor`, `TEST_INFRA.md SUCCESS_UNBLOCKED`, `TEST_INFRA.md
  ReceiptOcrProcessor`). Leave every other line byte-identical and keep the file pure ASCII. Do not
  touch `tools/doc_citation_known.txt` (no entry for these docs).
  The old status paragraph about the local-only backup plan that the previous attempt appended at the
  end of `TEST_INFRA.md` is gone with the revert; fold its facts into the rewritten document once.

## Task D — align the Compose compile/runtime versions (addendum, owner-authorized)

This addendum supersedes rule 3 ONLY for `app/build.gradle.kts` and `gradle/libs.versions.toml`: the
owner explicitly authorized touching those two files for this task. All other rules still apply
(no Gradle/adb/git, edit only the files named here, keep house style).

### Root cause (measured by the controller, offline cache)
- `com.google.ai.edge.litertlm:litertlm-android:0.20.1` pulls `com.google.ai.edge.litert:litert-api:2.4.1`,
  whose metadata requires `androidx.lifecycle:lifecycle-runtime:2.10.0`.
- The atomic group `androidx.lifecycle` therefore resolves to `2.10.0`, and
  `lifecycle-runtime-compose-android:2.10.0` requires `androidx.compose.runtime:runtime:1.9.0`,
  while `lifecycle-viewmodel-compose-android:2.10.0` requires `androidx.compose.ui:ui:1.9.0`.
- `compose-bom = "2024.09.00"` still pins the core Compose groups (`androidx.compose.ui`,
  `androidx.compose.foundation`, `androidx.compose.animation`, `androidx.compose.runtime`) to `1.7.0`
  on the compile classpath. On the debug runtime classpath the debug-only `ui-tooling`
  (`androidx.compose.ui:ui-tooling`) resolves to `1.9.0` and drags `foundation`/`animation` to `1.9.0`
  too, so the app code is compiled against `foundation-layout:1.7.0` (`FlowRow` without
  `FlowRowOverflow`) but the installed APK ships `foundation-layout:1.9.0`
  (`FlowRow(..., FlowRowOverflow, ...)`), which crashes the instrumented UI tests with
  `NoSuchMethodError` on `FlowRow`.
- All `1.9.0` artifacts for the four core Compose groups plus `ui-tooling`, `ui-test-junit4`,
  `ui-test`, `ui-test-manifest` are already present in the offline Gradle cache. No Compose BOM in
  the cache maps to `1.9.0` (cached BOMs are `2024.09.00`→1.7.0, `2025.05.01`→1.8.2,
  `2026.05.00`→1.11.1 and `ui-test-manifest:1.11.1` is missing), so the fix must not change the BOM.

### Exact design
D1. `gradle/libs.versions.toml`
- Keep `composeBom = "2024.09.00"` and every existing entry unchanged.
- Add one version entry (in the `[versions]` block, next to the other compose entries):
  ```toml
  # LiteRT-LM's lifecycle 2.10.0 requires Compose 1.9.0; the Compose BOM 2024.09.00 only pins 1.7.0.
  composeCore = "1.9.0"
  ```
- No new `[libraries]` entries are needed.

D2. `app/build.gradle.kts`
- Keep the existing `dependencies { ... }` block untouched (no new direct dependencies, no BOM change).
- Add, right above `dependencies {` (or right below it, before the first dependency line), one
  configuration-level alignment block with a short comment explaining why:
  ```kotlin
  // LiteRT-LM (litert-api 2.4.1) brings androidx.lifecycle 2.10.0, whose Compose artifacts require
  // Compose 1.9.0. The Compose BOM 2024.09.00 still constrains the core Compose groups to 1.7.0 on
  // the compile classpath while the debug runtime resolves them to 1.9.0 (via ui-tooling), which
  // crashes with NoSuchMethodError on FlowRow. Pin the four core groups to 1.9.0 everywhere;
  // material3 and the icon artifacts stay on the BOM.
  val composeCoreGroups = setOf(
      "androidx.compose.ui",
      "androidx.compose.foundation",
      "androidx.compose.animation",
      "androidx.compose.runtime",
  )
  configurations.configureEach {
      resolutionStrategy.eachDependency {
          if (requested.group in composeCoreGroups) {
              useVersion(libs.versions.composeCore.get())
          }
      }
  }
  ```
- Notes: use the existing `libs` catalog accessor style already used in this file; do not use
  `force` with hard-coded strings; do not touch `proguard-rules.pro`, signing code, or any other
  block. The four atomic groups then align all sibling modules (`ui-graphics`, `ui-tooling`,
  `foundation-layout`, `animation-core`, `runtime-saveable`, etc.) to `1.9.0` on every
  configuration (compile, debug/release runtime, unit tests, androidTest, lint).

D3. Verification belongs to the controller (do NOT run Gradle/git/adb). Final report: the two files
changed, the exact blocks added, and anything you could not do.

Task D landed. On the handset the `NoSuchMethodError` on `FlowRow` is gone (13 instrumented tests run;
4 pass). The remaining failures have a second, unrelated cause, fixed by Task E below.

## Task E — androidTest: one-time app-lock suggestion dialog opens a second Compose root

Measured on `R58X30GS9QJ` after Task D (fresh debug install, app data empty):
- `MainActivity.kt` (`RialKhanMainApp`) shows an `AlertDialog` (the one-time app-lock suggestion)
  while `!prefs.appLockEnabled && !prefs.appLockSuggestionShown && anyMethod`. On a fresh install
  that is true, so the dialog window (1080x607 px) sits over the shell for the whole instrumented
  pass and is a second Compose root next to the 1080x2340 main window (confirmed with
  `dumpsys window windows`: two visible `com.rialkhan.app.rkdev/...MainActivity` windows, and the
  uiautomator dump shows title + text + two buttons of the dialog).
- Every helper that calls `rule.onRoot().fetchSemanticsNode()` then throws
  `AssertionError: Failed: assertExists. Reason: Expected exactly '1' node but found '2' nodes that
  satisfy: (isRoot)`. That is the failure of AccessGateTest (3 tests), HistoryPersistenceTest (3
  tests) and DriveSendResultTest (1 test).
- SignOutFollowsTheCardTest fails with its own precondition
  (`this measurement needs a Drive session on record, and prefs hold []`) because the debug package
  has never signed in; its KDoc says to run it on a handset where the owner signed in once. Do NOT
  change that assertion or fake a session.

Task E is test-infrastructure only (files under `app/src/androidTest`); no production file changes.
Do NOT run Gradle/adb/git. Keep existing comments intact; add only short comments where named.

### E1. `app/src/androidTest/java/com/rialkhan/app/AppStateReset.kt`
Add, below `resetSignedInState()`:
```kotlin
/**
 * Skip the one-time app-lock suggestion dialog.
 *
 * On a fresh install `MainActivity` shows that `AlertDialog` on first launch (app lock off, suggestion
 * never shown, a biometric method available). It is a modal window over the shell and a second Compose
 * root, so a UI test that starts from empty app data sees two roots and `onRoot()` refuses the
 * ambiguous matcher. Writing the flag the dialog itself writes on dismissal is the state a returning
 * user has; no session, database or other preference is touched.
 */
internal fun markAppLockSuggestionShown() {
    val target = InstrumentationRegistry.getInstrumentation().targetContext
    target.getSharedPreferences("rialkhan_preferences", android.content.Context.MODE_PRIVATE)
        .edit()
        .putBoolean(com.rialkhan.app.util.ThemePreferencesManager.KEY_APP_LOCK_SUGGESTION, true)
        .commit()
}
```

### E2. Call it first in each UI class's `@Before`, before `ActivityScenario.launch(...)`
- `app/src/androidTest/java/com/rialkhan/app/AccessGateTest.kt` — first statement of
  `holdNoAccountAndLaunch()` (before `resetSignedInState()`).
- `app/src/androidTest/java/com/rialkhan/app/HistoryPersistenceTest.kt` — first statement of
  `launchIntoTheManualTab()` (before `resetSignedInState()`).
- `app/src/androidTest/java/com/rialkhan/app/MoneyConversionTest.kt` — first statement of
  `launchIntoTheManualTab()`.
- `app/src/androidTest/java/com/rialkhan/app/CopyBadgeExpiryTest.kt` — first statement of
  `launchIntoTheManualTab()`.
- `app/src/androidTest/java/com/rialkhan/app/SignOutFollowsTheCardTest.kt` — first statement of
  `launchWithTheSessionAlreadyOnTheHandset()`.
- `app/src/androidTest/java/com/rialkhan/app/auth/DriveSendResultTest.kt` — first statement of
  `launchWithTheOwnersSessionIntact()`; add the import for `com.rialkhan.app.markAppLockSuggestionShown`.
  It writes only a display preference; keep the existing "No resetSignedInState()" comment untouched.

### E3. `app/src/androidTest/java/com/rialkhan/app/UiScroll.kt` — one shared viewport helper
Add below `scrollStep` (imports needed: `androidx.compose.ui.geometry.Rect`, `androidx.compose.ui.test.isRoot`):
```kotlin
/**
 * Bounds of the app's own window for on-screen checks, even when a second Compose root is open.
 *
 * `onRoot()` refuses a layout with more than one root (a dialog or a popup during a measurement).
 * The window under test is the largest root; an overlay dialog is the smaller one.
 */
internal fun ComposeTestRule.viewportBounds(): Rect =
    onAllNodes(isRoot()).fetchSemanticsNodes()
        .maxByOrNull { it.boundsInRoot.width * it.boundsInRoot.height }
        ?.boundsInRoot
        ?: error("no Compose root on screen")
```

### E4. Replace the single-root viewport reads with `rule.viewportBounds()`
- `AccessGateTest.kt` `isDisplayed`: `val viewport = rule.viewportBounds()` (import removal of
  `onRoot` only if it becomes unused in that file; do not touch other `onRoot` uses).
- `HistoryPersistenceTest.kt` `clickConverterSaveButton`: `val viewportHeight = rule.viewportBounds().height`
  and `isDisplayed`: `val viewport = rule.viewportBounds()`.
- `SignOutFollowsTheCardTest.kt` `isDisplayed`: `val viewport = rule.viewportBounds()`.
- `DriveSendResultTest.kt` `isDisplayed`: `val viewport = rule.viewportBounds()` (add the
  `import com.rialkhan.app.viewportBounds`).
- `MoneyConversionTest.kt` `tappableArea()` fallback: `?: rule.viewportBounds()`.
- `CopyBadgeExpiryTest.kt` `tappableArea()` fallback: `?: rule.viewportBounds()`.
Leave any other `onRoot()` uses alone.

Final report: files changed, function added, and anything you could not do.

## Task F — `HistoryPersistenceTest`: filtered vs unfiltered empty-state assertion

Measured on `R58X30GS9QJ` after Task E:
- `HistoryPersistenceTest.savedConversionSurvivesReopenAndIsFilteredByItsNote` passed saving, reopen,
  Room persistence, note search, cancel-delete (row survives), and confirm-delete (row disappears),
  then failed at line 237 (`ensureVisible(hasText(EMPTY_HISTORY))` -> `no scrollable container is on screen`).
- Cause: at line 237 the search query (`NOTE_PROBE`) is still active (`filtersActive == true`).
  `HistoryScreen.kt:270` replaces the `LazyColumn` with `HistoryEmptyState(filtersActive = true)`,
  which displays `"چیزی پیدا نشد"` (`HistoryScreen.kt:772`), NOT `"تاریخچه خالی است"` (`EMPTY_HISTORY`).
  `"تاریخچه خالی است"` is displayed only AFTER the search filter is cleared (`filtersActive == false`).
  Also, while `HistoryEmptyState` is shown there is no scrollable container on screen, so `ensureVisible`
  must not be called for nodes that are already rendered in the static empty-state layout or header.

Task F touches ONLY `app/src/androidTest/java/com/rialkhan/app/HistoryPersistenceTest.kt`.
No production file changes. Do NOT run Gradle, adb, or git.

### F1. Constant for the filtered empty state (use `\uXXXX`, no new Persian literals)
In `HistoryPersistenceTest.kt` companion object, right below `EMPTY_HISTORY`:
```kotlin
        /** HistoryScreen.kt — the `HistoryEmptyState` heading while a search/type filter is active. */
        const val EMPTY_FILTERED_HISTORY =
            "\u0686\u06cc\u0632\u06cc \u067e\u06cc\u062f\u0627 \u0646\u0634\u062f"
```

### F2. Assert both empty states in `savedConversionSurvivesReopenAndIsFilteredByItsNote`
Replace lines 237–245:
```kotlin
        ensureVisible(hasText(EMPTY_HISTORY))
        rule.onNodeWithText(EMPTY_HISTORY).assertIsDisplayed()

        // Drop the filter: the figures have to be gone from the table, not merely hidden by the query.
        val clearSearch = hasContentDescription(CLEAR_SEARCH_ACTION) and hasClickAction()
        ensureVisible(clearSearch)
        rule.onNode(clearSearch).performClick()
        rule.waitUntilDoesNotExist(hasText(tomanFigure), TIMEOUT_MS)
        rule.waitUntilDoesNotExist(hasText(rialLine), TIMEOUT_MS)
```
with:
```kotlin
        // While the note search is still active, HistoryScreen shows the filtered empty state.
        rule.waitUntilExactlyOneExists(hasText(EMPTY_FILTERED_HISTORY), TIMEOUT_MS)
        rule.onNodeWithText(EMPTY_FILTERED_HISTORY).assertIsDisplayed()

        // Drop the filter: the figures have to be gone from the table, not merely hidden by the query,
        // and the unfiltered empty-history state must take over.
        val clearSearch = hasContentDescription(CLEAR_SEARCH_ACTION) and hasClickAction()
        rule.waitUntilExactlyOneExists(clearSearch, TIMEOUT_MS)
        rule.onNode(clearSearch).performClick()
        rule.waitUntilExactlyOneExists(hasText(EMPTY_HISTORY), TIMEOUT_MS)
        rule.onNodeWithText(EMPTY_HISTORY).assertIsDisplayed()
        rule.waitUntilDoesNotExist(hasText(tomanFigure), TIMEOUT_MS)
        rule.waitUntilDoesNotExist(hasText(rialLine), TIMEOUT_MS)
```

Final report: file changed, exact edit summary, and anything you could not do.
