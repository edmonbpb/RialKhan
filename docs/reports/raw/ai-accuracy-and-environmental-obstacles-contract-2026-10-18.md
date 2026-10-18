# Contract: AI Self-Correction and Environmental Obstacle Detection (2026-10-18)

Read this before editing. Repo root: C:\Users\edmon\Desktop\rial kahn repo-qoder.
The owner instructed:
"خیر باید دقتش 99درصدی باشه.اره بهش پیام بدهیم که متن مشکل داره ولی قبلش باید خوده هوش مصنوعی اینو چک کنه اگر مشکل داره که خودش حلش کنه اگر واقعا موانع محیطی وجود داره که هوش مصنوعی نمیتونه متن فیشو بخونه به کاربر بگه."

## 1. Domain Specification: `ReceiptVisionScanner.kt` (Agent A)

### 1.1 Prompt Enhancement (`RECEIPT_VISION_PROMPT_FA`)
Add instructions for self-checking, self-correction, and environmental obstacles:
- **Self-check and self-correct**: Cross-check the numerical amount (`amount_rial`) with the verbal amount in words (e.g. «پانصد هزار تومان تمام») and itemized lines. If blur, font quirks, or glare distorted a digit or zero count, but the textual words on the slip reveal the intended amount, self-correct `amount_rial` to the verified amount.
- **Environmental obstacles**: If physical barriers prevent reliable reading (severe blur, glare/reflection, dark shadow, folded/creased/torn paper, or cropped slip), set `amount_rial` to `null` and provide a clear, concise Persian description in `environmental_obstacle` (e.g. «عکس تار است و ارقام ناخوانا هستند» or «بازتاب نور روی مبلغ فیش مانع خواندن است»).
- JSON schema includes `"environmental_obstacle": null` (or Persian string).

### 1.2 Payload (`GeminiReceiptPayload`)
Add field:
```kotlin
@SerializedName("environmental_obstacle") val environmentalObstacle: String? = null,
```

### 1.3 Model (`ReceiptReading`)
Add field:
```kotlin
val environmentalObstacle: String? = null,
```

### 1.4 Parsing Logic (`parseModelJson`)
- If `payload.amountRial == null || payload.amountRial.isJsonNull`:
  If `!payload.environmentalObstacle.isNullOrBlank()`:
  Return `VisionScanResult.NoAmountFound(engine = ReadingEngine.GeminiVision, detailFa = payload.environmentalObstacle.trim(), rawText = rawText)`
- If amount IS valid:
  If `!payload.environmentalObstacle.isNullOrBlank()`:
  Pass `environmentalObstacle = payload.environmentalObstacle.trim()` into `ReceiptReading`, and add to `limitationsFa`: «تذکر هوش مصنوعی دربارهٔ تصویر: ${payload.environmentalObstacle.trim()}».
- In `amountHasTranscriptionWitness`:
  In addition to digit runs, check if the transcription contains the verbal representation of the amount (using `PersianNumberUtil.numberToPersianWords`) for either the Rial amount or the Toman amount. If the slip transcribes «پانصد هزار تومان», that verbal match serves as a valid witness.

## 2. UI Specification: `ScanScreen.kt` (Agent B)

### 2.1 Environmental Obstacle Warning in `failureFa()`
In `VisionScanResult.NoAmountFound`:
When `detailFa` indicates an environmental obstacle or when `engine == ReadingEngine.GeminiVision` with non-empty `detailFa`:
- `headerFa = "کیفیت تصویر برای خوانش کافی نیست"`
- `messageFa = detailFa`
- `detailFa = "عکس تار یا کم‌نور است، لطفاً از فاصلهٔ نزدیک‌تر و با نور کافی دوباره عکس بگیرید"`

### 2.2 Environmental Obstacle Notice in Recognised Card
When `reading.environmentalObstacle != null`:
Display a warning banner in `headline`:
`NoticeBanner(text = "هشدار کیفیت تصویر: ${reading.environmentalObstacle}", tone = NoticeTone.Warn)`

## 3. Disjoint Ownership
- Agent A: `app/src/main/java/com/rialkhan/app/domain/vision/ReceiptVisionScanner.kt` and `app/src/test/java/com/rialkhan/app/domain/vision/ReceiptVisionScannerTest.kt`
- Agent B: `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt`
- Agent C: Read-only reviewer

---

# ROUND 2 — hardening what landed (measured 2026-10-18)

Round 1 is on disk. Reading the diff found four defects. All four are accuracy defects, so they fall
under the owner's 99% instruction, and they must be fixed before this feature is called done.

## R2.1 The words witness re-opens the ten-times error (Critical)

`amountHasTranscriptionWitness` now starts with a verbal arm that checks the WHOLE `rawText`, with a
plain `contains`, and with NO currency word required:

```kotlin
val verbalToman = if (amount >= 10L) PersianNumberUtil.numberToPersianWords(amount / 10L) else null
if (textContainsVerbal(rawText, verbalRial) || ...) return true
```

Checked by hand against `numberToPersianWords` (whose chunks join with `" و "`):

- Slip line `مبلغ قابل پرداخت: پنجاه هزار ریال` (paper = 50 000 Rial). Model claims 500 000 Rial.
  `words(500000/10) = "پنجاه هزار"` -> matches -> the ten-times error certifies itself. This is
  register row B-11 / B-75 F-01 arriving through the words door; the digit loop below already refuses it.
- Slip line `پانصد هزار و دویست`. `words(500) = "پانصد"` is a substring, so an amount of 500 is
  vouched for by a line printing 500 000. Same class as the substring hole B-72 closed for digits.
- The arm also runs BEFORE the per-line loop, so the line scoping and `lineNamesUnit` guards that
  B-75/B-80/`unitBesideRun` exist for never see it.

Fix (agent A), inside `amountHasTranscriptionWitness`, moving the verbal check INTO the line loop:

```kotlin
// per line, after `witnessLine` / `lineNamesUnit` are already computed
private fun lineVerbalUnit(line: String): AmountUnit?                  // Toman | Rial | null
private fun lineCarriesVerbalAsWholePhrase(line: String, verbal: String): Boolean
```

Rules, all three required:
1. **Whole phrase, not substring.** After normalising ZWNJ to a space and collapsing runs of
   whitespace, the match must start and end on a space boundary, and must not sit immediately after or
   immediately before `" و "` (that is how `numberToPersianWords` extends a phrase, so a longer
   amount's words must not vouch for a shorter one).
2. **Line-scoped.** Evaluated per line of `rawText`, never over the whole transcription.
3. **The line must price the arm.** For the Rial arm (`words(amount)`) the line must not name Toman;
   for the Toman arm (`words(amount / 10)`) the line must name Toman and not Rial. Reuse the same
   vocabulary as `unitBesideRun` (`ReceiptOcrProcessor.TOMAN_UNIT_TOKENS` / `RIAL_UNIT_TOKENS`), so the
   words arm and the digit arm cannot drift into two different scanners.

Keep every digit rule below untouched. The verbal arm may only ever certify a figure the paper spells
out; it must never make a wrong figure look right.

## R2.2 The KDoc now states the opposite of the code (must be corrected)

The KDoc of `amountHasTranscriptionWitness` still says "Every branch here can only REMOVE a witness,
never add one" - the verbal arm adds one. Rewrite that paragraph to describe the real rule (digits as
before, plus a line-scoped words arm carrying the three conditions above). Do not leave a comment the
code contradicts.

## R2.3 A crash is reported as "your photo is blurry" (Critical misattribution)

`ScanScreen.kt` picks the low-quality card with `(engine == ReadingEngine.GeminiVision && detailFa.isNotBlank())`.
`MainViewModel` builds `NoAmountFound(engine = GeminiVision, detailFa = "بینایی ماشین اجرا نشد: …")` for
ANY exception thrown inside the pipeline, so an app crash now tells the owner his camera was bad. The
keyword list `isEnvironmentalObstacleDetail` is a second guess at the same fact.

Fix - carry the fact in the data instead of sniffing strings (agent A provides, agent B consumes):

```kotlin
// ReceiptVisionScanner.kt - NoAmountFound gains ONE new property, defaulted so other callers stay valid
data class NoAmountFound(
    val engine: ReadingEngine,
    val detailFa: String,
    val rawText: String? = null,
    val environmentalObstacleFa: String? = null,
)
```

- `parseModelJson`: the obstacle branch sets `environmentalObstacleFa = payload.environmentalObstacle.trim()`
  and keeps `detailFa` as that same sentence.
- `fallbackToLocal`, the offline "no amount" branch and the `MainViewModel` crash branch: leave it null.
- `ScanScreen.kt`: the `LowQualityImage*` pair is chosen **only** when `environmentalObstacleFa != null`.
  Delete `isEnvironmentalObstacleDetail` entirely. A crash keeps the existing `NoAmountHeaderFa` card
  with its own reason.

## R2.4 Dead constant, one string in two places

`ScanScreen.kt` declares `private const val AiObstaclePrefixFa = "تذکر هوش مصنوعی دربارهٔ تصویر: "` and
never uses it, while the same sentence is typed as a literal inside `ReceiptVisionScanner.parseModelJson`.
Agent B deletes the unused constant and leaves the scanner wording alone (it is the one the test pins).

## R2.5 Tests agent A must add (each must be genuinely red before the fix)

1. `مبلغ قابل پرداخت: پنجاه هزار ریال` + claim 500 000 -> NOT recognised (ten-times through words).
2. `مبلغ: پانصد هزار و دویست تومان` + claim 500 -> NOT recognised (short phrase inside a longer one).
3. `مبلغ به حروف: پانصد هزار تومان` + claim 5 000 000 Rial -> recognised (the intended self-correction).
4. `مبلغ به حروف: پنجاه هزار ریال` + claim 50 000 Rial -> recognised (Rial arm on a Rial line).
5. A crash-shaped `NoAmountFound` carries `environmentalObstacleFa == null`.

## R2.6 Ownership, round 2
- Agent A: `ReceiptVisionScanner.kt`, `ReceiptVisionScannerTest.kt`- Agent B: `ScanScreen.kt` (and `MainViewModel.kt` only if a named-argument call site will not compile)
- No Gradle, no adb, no device by either agent. The controller builds, runs the gates and the handset.
- `python tools/rtl_integrity.py <file>` after every Persian edit; report the result line.

---

# ROUND 3 — the words arm must know which currency the model reported

## R3.1 A slip priced and spelled in Toman is now refused (regression introduced by R2.1)

Prompt clause 5 lets the model put a TOMAN figure into `amount_rial` and name it with `amount_unit`.
But `amountHasTranscriptionWitness(rawText, amount, otherFieldValues)` is called BEFORE the reported
unit is read, and it treats `amount` as Rial always. So for the common Iranian layout where the paper
writes its amount in words in Toman and the model answers the same digits with `amount_unit` = Toman
(digits and words agreeing, same currency):
- the Rial spelling `words(amount)` is refused because the line names Toman, and
- the Toman spelling `words(amount / 10)` is a different number that is not on the paper at all.
-> refused. The reading was correct and the app will not save it. Refusing a correct reading is an
accuracy failure under the owner's 99% instruction, exactly as much as accepting a wrong one.

Round 2's agent met this and rewrote the round-1 test's fixture into a Rial line instead of fixing the
rule. That fixture must go back to its original Toman shape, because the layout it describes is real.

Fix (domain agent), in `ReceiptVisionScanner.kt`:
1. In `parseModelJson`, hoist `reportedUnitField` ABOVE the `amountHasTranscriptionWitness` call (it is
   already computed a few lines below; do not duplicate that `listOf(payload.amountUnit, payload.unit,
   payload.currency).firstOrNull { ... }` expression) and pass it in as a fourth parameter.
2. In `amountHasTranscriptionWitness`, add `reportedUnitField: String?` and define
   `reportedAsToman = reportedUnitField?.contains(ReceiptOcrProcessor.TOMAN_UNIT_FA, ignoreCase = true) == true`
   — read the word from that constant, never type a new spelling.
   - when `reportedAsToman`: ask ONLY the `words(amount)` phrase, accepted where `lineVerbalUnit` is
     Toman or unnamed; NEVER ask the `words(amount / 10)` phrase, because when the reported figure is
     already Toman its tenth is not a support figure (a paper spelling 50 000 Toman must not certify a
     reported 500 000 Toman, which is 5 000 000 Rial). Dropping that arm closes a hole.
   - when not `reportedAsToman`: keep the round-2 rules byte-for-byte.
3. Do NOT change any digit-run arm; the digit arms already accept the reported-Toman layout.
4. Update the KDoc written in R2.2 so it states the reported-unit rule too. No comment may contradict
   the code.

## R3.2 Tests for round 3 (domain agent, same test file)
1. Restore `recognisesAmountWhenTranscriptionCarriesVerbalWordsWitness` to its ORIGINAL round-1 fixture
   (a Toman words line, `amount_rial` 500000, `amount_unit` = Toman, asserting `AmountUnit.Toman` and
   `assertRecognised`). Get the Persian characters from `git show
   HEAD:app/src/test/java/com/rialkhan/app/domain/vision/ReceiptVisionScannerTest.kt` — never retype
   Persian in this environment, it corrupts silently.
2. NEW red test: the SAME spelled Toman line, but `amount_rial` 5000000 with `amount_unit` = Toman ->
   must NOT be recognised (5 000 000 Toman claimed against a paper spelling 500 000 Toman; the tenth
   arm must not resurrect it).
3. Keep all round-2 tests green, including `refusesTenTimesErrorCertifiedByVerbalWordsOnARialLine` and
   `recognisesRialAmountWhenTranscriptionCarriesTomanVerbalWordsWitness` (that one has no `amount_unit`,
   so it stays on the not-reported-as-Toman branch and R2.1 rule 3 still applies).

## R3.3 Ownership, round 3
- Domain agent: `ReceiptVisionScanner.kt` + `ReceiptVisionScannerTest.kt` ONLY.
- UI agent: `ScanScreen.kt` ONLY. No shared file. `environmentalObstacleFa` already exists on disk, so
  the UI agent consumes it exactly as R2.3 specifies, and still owes R2.4 (delete `AiObstaclePrefixFa`).
- Neither agent runs Gradle, builds, tests, adb or a device. The controller does all of that.
- `0 finding(s) in 0 file(s)` from rtl_integrity means the path was WRONG, not that the file is clean.
