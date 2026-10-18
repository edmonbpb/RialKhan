# Receipt reading: accuracy gate, obstacle notice, and the handset witness (2026-10-18)

Repo root: C:\Users\edmon\Desktop\rial kahn repo-qoder.
Owner instruction this round (verbatim, Persian):
"خیر باید دقتش 99درصدی باشه.اره بهش پیام بدهیم که متن مشکل داره ولی قبلش باید خوده هوش مصنوعی اینو چک کنه اگر مشکل داره که خودش حلش کنه اگر واقعا موانع محیطی وجود داره که هوش مصنوعی نمیتونه متن فیشو بخونه به کاربر بگه."

Read as two product rules, not one: (1) the model must check and correct its own reading before any
message reaches the user; (2) only a real physical obstacle - blur, glare, shadow, fold, torn paper,
cropped frame - may be reported to the user, and it must be reported plainly.

## 1. What the handset actually did (measured, not inferred)

Device: SM-A155F, serial `R58X30GS9QJ`, the owner's own phone, named by the owner in this session.
The owner put a paper receipt in front of the camera. Screen hierarchy read with
`uiautomator dump` (raw dumps kept untracked and masked; three 9+-digit runs replaced with MASKED).

Measured on screen after one shutter press:

- amount card: `500,000` Toman and `5,000,000` Rial, matching the printed slip the owner read aloud;
- words line: the receipt's own spelled figure, accepted as a witness for the number;
- saved through the save control, then re-read on the history tab: the count line went 4 -> 5
  stored items and the newest row carried the scan label, today's timestamp, both figures, the words
  line, the note naming Google's vision engine, and an `open receipt photo` control - so the frame
  that produced the number was stored beside the row, not a second encode.

One caveat was visible on the result card, and it is the honest part of this record: the reading was
flagged because the model's own transcription did not carry its date/time field. That is register row
B-70's caveat panel firing on a real handset - the first device sighting of it - not a code claim.

## 2. What was built

`domain/vision/ReceiptVisionScanner.kt`

- prompt items 7 and 8: the model is told to reconcile its numeric amount against the amount spelled
  in words and the item lines, correct itself where blur or a font cost it a zero, and answer
  `amount_rial: null` plus `environmental_obstacle` (a short Persian sentence) when the photo itself
  is the obstacle.
- `GeminiReceiptPayload.environmentalObstacle` reads that key; `ReceiptReading.environmentalObstacle`
  carries it on a reading that still succeeded, and it is appended to `limitationsFa`, so a usable
  photo with a real flaw is shown as usable AND flawed.
- `VisionScanResult.NoAmountFound.environmentalObstacleFa` carries the obstacle as DATA. Only the
  obstacle branch sets it; the offline ML Kit miss, the local "no amount" miss and the
  `MainViewModel` crash branch all leave it null.

`ui/screens/ScanScreen.kt`

- the failure card is chosen by `environmentalObstacleFa != null`, never by sniffing Persian keywords
  out of `detailFa`. This replaced an earlier version of mine that asked the engine and a
  `startsWith` on a hand-typed Persian sentence - which is exactly how a dead pipeline got announced
  as "your photo is blurry".
- a recognised reading with an obstacle draws the photo-quality warning above the amount card.
- `failureFa()` and `ScanFailureFa` widened `private` -> `internal` so the seam is callable from a
  JVM test. No behaviour or wording changed in that widening.

The verbal (words) arm of the amount witness is priced line by line: a spelled figure certifies only
the currency that same line names, it must stand as one whole space-delimited phrase, and it may not
sit directly beside the chunk joiner the words table uses - so a longer spelled amount cannot vouch
for a shorter claimed one. This closed the hole round 1 left open, where a plain `contains` over the
whole transcription let a Rial line spelling a claimed tenth certify it.

## 3. Falsification (the part that makes the green mean something)

New class `app/src/test/java/com/rialkhan/app/ui/screens/ScanObstacleCardTest.kt`, 5 cases, driving
the production `failureFa()` directly. Its Persian needles are sliced at run time out of the files
that own them, each behind an anchor asserted to occur once, and codepoint-checked - nothing typed.

| break | what it restores | red |
|---|---|---|
| `sniff` | engine + non-blank `detailFa` picks the photo card (round-1 logic) | 1 - `aCrashIsNotRenderedAsAComplaintAboutThePhoto` |
| `flip` | the branch inverted, `obstacle == null` | 4 - all four behaviour cases |

Both breaks reverted byte-identically (`sha256` prefix `0ae2eb76e010`, reported by the restore path
itself). `BUILD FAILED in 3m 12s` on break 1 with `5 tests completed, 1 failed`.

Base before the breaks: 71 classes / 892 tests / 0 failures / 0 errors, `BUILD SUCCESSFUL in 6m 22s`,
and the result XMLs are newer than the newest source (17:03 vs 16:53) - freshness measured, not
assumed. The vision package alone: 3 classes / 100 tests / 0 failures, including the nine obstacle and
verbal cases.

## 4. What this does NOT prove

- The two obstacle-card cases stay GREEN under the `sniff` break; only the crash case carries that
  rule. So "the guard bites" is true of one case, and the card-content cases are weaker than they look.
- Nobody has shown the handset a deliberately blurry receipt yet. The obstacle card is proven at the
  seam, not seen on glass.
- The verbal self-correction has not been exercised on real paper: the owner's receipt printed its
  figure in digits, so the words arm was never the only witness on the device.
- 99 percent is a target, not a measurement. There is no per-figure accuracy number for this app on
  any device; the honest statement is that a wrong figure that the slip does not support is now
  refused instead of displayed.

## 5. Gates run after this round

`tools/doc_citation_audit.py --known` on four scopes: 329 / 539 / 418 / 628 citations, all PASS.
`tools/doc_name_audit.py`: 3551 occurrences, 0 unadjudicated. `tools/rtl_integrity.py`: 0 findings.
`tools/witness_audit.py`: 0 references pointing at nothing. Sixteen pointers that my own code edits
had rotted were converted to symbol citations rather than waived; two dated historical numbers were
left under their existing written adjudications.
## 6. The reading was heard (cloud voice, same handset, same receipt)

Sections 1 to 5 describe a card that can name a photo obstacle. They say nothing about the spoken
reading, because when they were written the read-aloud control on this handset was still the silent
no-op measured in `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`. That is now closed,
and it was closed on glass rather than in a JVM.

Install: `installDebug` on `R58X30GS9QJ`. The first attempt failed and no reason was captured; the
second reported "Installed on 1 device". The first failure is recorded as unexplained instead of
being written off as noise.

Press, then evidence, in the order it was taken:

- the read-aloud control was located by its own label in a `uiautomator dump` taken at that moment and
  tapped at 20:21:07 - a label match, never remembered coordinates;
- `dumpsys audio` then carried an `AudioTrack` at 18:21:10 (the two-tone chime that precedes every
  reading) and a `MediaPlayer` whose package is `com.rialkhan.app.rkdev` at 18:21:11, released at
  18:21:13: a start and a clean end, not a player left holding a dead stream;
- SoundCraft named the same package as `lastStartedPackageName`, so the sound was ours and not another
  app's;
- `cacheDir/voice/` was empty afterwards - the delete-after-play rule measured, not assumed;
- no blocked notice stood on the card, so the failure wording had no failure to word;
- the owner was then asked whether the whole phrase had been spoken, and answered verbatim:
  "اره صداش امد درست گفت".

The phrase on offer was the app's own words line for this slip, `مبلغ به حروف: پانصد هزار تومان تمام` - words, not digits, which is
what the contract asked for and what the cloud voice received.

The two clocks disagree by two hours (20:21 on screen, 18:21 in `dumpsys audio`). The reason was not
established, so both stamps are quoted exactly as printed and no ordering is claimed across them; the
sequence above rests on the order inside each source.

What this witness covers, and what it does not. It shows that one press produced sound owned by our
package, that the sound started and ended, that the temporary file was cleaned up, and - by the
owner's ears, which no instrument here can replace - that the Persian was intelligible and the amount
was right. It does not measure loudness in a noisy room, it does not show the phone's own engine being
removed (that engine is still wired for the assistant lane, by decision), and it is one press on one
handset, not a rate.

## 7. The address gate went red afterwards, and why that is the round's fault, not the tree's

Section 5 recorded the four citation scopes as passing. That was true when it was measured, and it
stopped being true an hour later without anyone editing a document: this round inserted 100 lines into
`util/SpeechHelper.kt`, 77 into `ui/viewmodel/MainViewModel.kt` (5 removed), 56 into
`ui/screens/ScanScreen.kt` (12 removed) and 19 into `ui/camera/ReceiptCameraPreview.kt` (2 removed) -
all four measured with `git diff --numstat`. Every line below an insertion moves, so every document
pointer that named a number in those files started naming a different line. Measured after the fact:
46 unadjudicated pointers in `docs/`, 9 in the root documents, 6 in code comments, and 4 adjudication
entries left excusing nothing.

Two of those deserve naming, because the gate had been passing them for the wrong reason:

- `SpeechHelper.kt:473` was cited five times across three documents as the place that asks the platform
  which recogniser answered. Line 473 today is a string constant named `RecogniserRouteTransportFa`;
  the function is at 624. The gate called the pointer fine because the cited line and the citing row
  both contain the word "route". A shared word is not an address.
- `SpeechHelper.kt:200` was cited in a row whose whole claim is that `onError` is *not* there. Line 200
  today is a documentation line about a reading that does not happen, and the gate passed it because
  both sides contain the word "reading".

The repair, all of it ASCII-only and all of it verified by a guard that the non-ASCII content of every
touched line is byte-identical before and after, so no Persian wording moved:

- 55 pointers in `docs/ISSUES.md`, `docs/STEPS.md` and the five root documents lost their number and
  kept their file, because the symbol they meant was already written beside them;
- 6 pointers inside code comments were repaired in place by naming the symbol, since a comment row has
  no id cell and no adjudication entry can reach it;
- 4 claims in the B-40 row that were written in the present tense and measured false today were
  reworded to name what they describe instead of an address;
- 2 numbers that *are* the subject of their sentence (a row auditing a wrong pin, and a step recording
  a then-current line) kept their number but lost the citation shape, so they read as history;
- 4 idle entries in `tools/doc_citation_known.txt` were deleted, each with a dated `# RETIRED` line
  saying why. An idle waiver is a standing excuse for whatever lands at that address next.

After the repair, `python tools/live_counts.py` reads: rtl 0 findings over 788 files; names 3552
occurrences, 0 unadjudicated; citations 274 / 475 / 365 / 566 across the four scopes, all rc=0;
witness 0 references pointing at nothing; closed-row asks 31; bare-pointer sweep 2 unbound, both
deliberate; census 77 needles, 0 zero-carrier. Verdict: "every label was read on every tool, and no
gate reported a finding." The counts in section 5 above are the pre-repair state and are left as they
were written; these are the current ones.

The lesson is the one this repo keeps paying for: a pointer that names a line number is already wrong
the next time anyone edits the file above it, and the gate can only catch it when the new line happens
to share no word with the row. The durable form is the symbol, and where a number must survive as
history it should be written as history rather than shaped like an address.

