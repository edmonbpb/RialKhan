# Contract: the stored receipt photo must be readable by a DIFFERENT AI later (2026-10-18)

Repo root: C:\Users\edmon\Desktop\rial kahn repo-qoder

Owner's decision, verbatim: "درباره عکسها هم باید با کیفیت باشه در حدی که یک هوش مصنوعی دیگری بتونه اون رو بخونه!"
(and about the photos: they must be good quality — to the degree that ANOTHER AI can read them.)

Owner's decision on voice, verbatim: "اره باید فقط از مدلهای گوگل انلاین استفاده کنه و هر کاربر باید کلید خودش را وارد کنه"
(only Google's online models, and every user must enter their own key). That part is
`cloud-voice-reading-contract-2026-10-18.md`; this file is only about the picture.

## Measured today, on the owner's handset

- The frame stored for this morning's scan: `files/receipts/receipt_55.jpg` — pulled with
  `adb exec-out` (never `shell cat`, which corrupts binaries), **145,187 bytes, valid JPEG, 900x1200**.
- Zooming that stored file 4x showed the printed date `۱۴۰۵/۰۷/۰۶ ۱۸:۲۲` and the printed amount
  `۵,۰۰۰,۰۰۰ ریال` clearly enough for a human to read. The app had reported the year as **۱۴۰۳**
  (register row B-91). So the stored picture is not the reason the year was wrong - the reading was -
  but it does mean the current encode is close to the floor of what is still legible.
- The bottom of the slip was covered by a cardboard box and the top was outside the frame, and the app
  still returned a confident, complete answer with no obstacle notice.

## Why the current picture cannot hold more detail than this

`util/ImageEncoder.kt:21` `VISION_MAX_EDGE = 1200` and `:25` `JPEG_QUALITY = 85`.
`MainViewModel.persistHistoryItem` encodes the frame with those defaults, so the archive is the
model's thumbnail, not the photo. Worse: the full-resolution capture is deleted right after decode
(`ui/camera/ReceiptCameraPreview.kt:361` `target.delete()`), so nothing with more detail survives
anywhere on the device after the scan finishes.

Re-encoding the existing 900x1200 bitmap at a bigger size would add **zero** information. The fix has
to keep the bytes that came off the sensor, not upscale what is left.

## Design (fixed)

1. **One stored picture, and it is the capture, not the model's copy.** Keep the original JPEG bytes
   produced by `ImageCapture` (camera lane) or the picked file's bytes (gallery lane) and store those
   as the receipt picture. The vision request keeps sending its own 1200px / quality-85 encode, so
   `SPEC.md §2.1`'s pixel ceiling for the model is untouched.
2. **Bound the archive, do not trust the sensor.** CameraX is configured with no resolution selector
   (`ReceiptCameraPreview.kt:151-153`), so the still size is whatever the device chooses - on a 50 MP
   phone that is megabytes per receipt. Store the original bytes only when they are within
   `ARCHIVE_MAX_BYTES`; above that, re-encode the *decoded-at-full-detail* bitmap at long edge
   `ARCHIVE_MAX_EDGE = 2560`, quality 92. Both numbers are a proposal, and the row below says what has
   to be measured before they are treated as right.
3. **Never hold a giant bitmap in memory.** Decode for the model with `inSampleSize` as today; keep the
   archive as bytes on disk, not as a second `Bitmap`. This is a 4 GB handset.
4. **The picture and the number must stay the same picture.** Whatever bytes are stored must be the
   frame that produced the stored amount - the invariant `ScanScreen.kt`'s own comment claims today
   ("the picture in Drive is the picture that produced this number"). Storing a bigger copy of the
   same capture keeps that true; storing a second, differently-cropped capture would break it.
5. **Deletion, clear-all, and Drive must follow the bigger file.** `ReceiptMediaStore.remove()` /
   `clearAll()` already handle the file; the Drive budget `MAX_MEDIA_BYTES = 60_000_000` /
   `MAX_MEDIA_COUNT = 800` was sized for ~145 KB pictures, so it silently changes meaning. It must be
   re-derived from the measured archive size, not left as a number that no longer matches reality.

## What must be measured, not assumed

- Real archive size on SM-A155F for the same receipt, at: raw CameraX still, and 2560/92. Report bytes.
- Whether the bigger archive actually helps a *second* reader: send the stored archive to the vision
  model as a fresh read and see whether the date comes back `۱۴۰۵`. If it still says ۱۴۰۳, resolution
  is not the reason and B-91 stays a model-trust problem, not a pixel problem.
- Drive head-room after the change: how many receipts fit in `MAX_MEDIA_BYTES` at the measured size.

## Measured: can a SECOND AI read the current archive? (same day)

The stored `receipt_55.jpg` (145,187 bytes, 900x1200) was sent to a fresh `gemini-2.5-flash` vision
call at temperature 0, with an explicit "write UNREADABLE rather than guess" instruction. Answer,
verbatim from `temp_reader_answer.txt` at the time of writing:

| field | second reader said | ground truth (owner's eyes on the paper) |
|---|---|---|
| amount | 5,000,000 Rial | **correct** |
| tracking | 6966 | **correct** |
| date | 1402-07-05 | paper says 1405-07-06 - **wrong year and wrong day** |
| time | 18:12 | paper says 18:22 - **wrong** |
| store | "darkub sakhteman" | owner says the app's name was wrong too - a third, different guess |

Three things follow, and they are measurements rather than opinions:

1. **For the amount - the job the owner named as the core one - the current 1200px archive is
   enough.** Two independent readers agreed on it and on the tracking code.
2. **For the small print it is not enough.** The date came back three different ways (the app's own
   1403-07-06, this reader's 1402-07-05, the paper's 1405-07-06). Small digits on thermal paper are at
   or below the resolution floor, which is exactly the case the owner's "another AI must be able to
   read it" rule is about.
3. **A bigger archive cannot be proven to help from this file** - the detail is already gone from the
   900x1200 encode. The bound in section "Design" must therefore be settled on a fresh capture, by
   re-running this same second-reader test against the new archive and checking the date, not the
   amount. Until that run exists, "2560/92 fixes the small print" is a hypothesis, written here as one.

## Files this lane touches (all disjoint from the voice lane except ScanScreen.kt)

- `app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt` — stop deleting the capture;
  hand its bytes to the caller beside the decoded bitmap.
- `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt` — carry the archive bytes with the
  frame; pass them to `persistHistoryItem`. **Agent B owns this file until it reports back.**
- `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` — persist the archive bytes.
- `app/src/main/java/com/rialkhan/app/data/media/ReceiptMediaStore.kt` — archive bounds + budget.
- `app/src/main/java/com/rialkhan/app/util/ImageEncoder.kt` — archive constants and a
  bytes-in/bytes-out path that does not rescale.
- tests for the pure parts (which bytes get stored, the bound decision, the same-frame invariant).

## Found after the wiring landed: the archive could belong to a different frame

The same-frame invariant above was tested where the bytes are chosen and where they are written, and
it was NOT tested where the two entry points meet the screen state. Reading that meeting is what found
this, not a test.

`ScanScreen` holds the capture bytes in one piece of Compose state beside the frame. The shutter wrote
both; the gallery picker wrote only the frame and left the bytes as they were. So the sequence
"take a photo, then pick a different receipt from the gallery, then save" stored the FIRST picture
against the SECOND reading - a photo attached to a row that never saw it, which is the same class of
silent substitution this contract forbids for the voice lane.

Fixed by moving the bytes into `readFrame`, the function whose own documentation already calls it the
single entry point for the shutter and the picker. It now takes the archive as a parameter and assigns
it next to the frame, so the picker - which passes none - clears it, and the two can no longer drift
apart. A gallery row therefore stores what it stored before this lane existed: `ImageEncoder.archiveBytes`
falls back to the decoded frame when there are no capture bytes, which is the behaviour
`ReceiptArchiveTest.noCaptureBytesStoresWhatWasStoredBeforeTheArchiveLaneExisted` already pins.

What this does NOT have: an automated witness. The defect lived in Compose state, which no JVM test in
this tree reaches, and inventing a pure function to wrap a one-line assignment would produce a test
that only ever proves itself. The honest check is on the handset - shoot a receipt, then pick a
different one from the gallery, save, and look at which picture the row opens. That check has not been
run; it needs the owner's permission to add a row to their history.
