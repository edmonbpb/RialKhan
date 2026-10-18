# Contract: read the amount aloud through Google's API, not the phone's own voice engine (2026-10-18)

Repo root: C:\Users\edmon\Desktop\rial kahn repo-qoder

Owner's decision, verbatim: "برای این مشکل از api google استفاده میکنیم! نه موتور افلاین"
(for this problem we use the Google API, not the offline engine).

Owner's scope for the scan lane, verbatim: "اصلی ترین کاری که از بخش اسکن فیش داریم اینکه بتونه از روی
فیش مبلغو رو دقیقا شناسایی کنه و بتونه اون مبلغو بخونه بصورت صوتی ... همون عکسی که گرفته میشه از فیش
باید ذخیره بشه"

## Measured on the owner's handset today (do not re-derive)

- SM-A155F, `com.rialkhan.app.rkdev`. Pressing `بلندخوانی مبلغ` on the scan result produced **no
  speech, no log line, and no audio player for our uid** (`dumpsys audio` showed only Twitter/YouTube/
  Spotify). `settings get secure tts_default_synth` = `com.samsung.SMT`.
- `SpeechHelper.speak` returns before touching the engine when `ttsReady` is false
  (`util/SpeechHelper.kt:128-141`), and the scan screen shows **no reason** when it does. That silent
  no-op is the defect this contract closes.

## Measured against the live API today (do not re-probe; each probe spends the owner's quota)

Using the debug build's own key from `.env` (`app/build.gradle.kts:18-24`), never printed:

- Models this key can see: `gemini-2.5-flash-preview-tts`, `gemini-2.5-pro-preview-tts`,
  `gemini-3.1-flash-tts-preview`, `gemini-3.8-flash-tts`, `gemini-3.8-flash-lite-tts`.
- **Working request** (HTTP 200) to `https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash-tts:generateContent`,
  header `x-goog-api-key`, body:

```json
{"contents":[{"role":"user","parts":[{"text":"<persian phrase>"}]}],
 "generationConfig":{"responseModalities":["AUDIO"],
                     "speechConfig":{"voiceConfig":{"voice":"Kore"}}}}
```

- Response: `candidates[0].content.parts[0].inlineData` = `mimeType "audio/wav"`, base64 `data`
  decoding to **777,956 bytes, RIFF/WAVE, 1 channel, 24,000 Hz, 16 bit**. `usageMetadata.candidatesTokenCount` = 402 for a 158-character Persian sentence.
- **The older documented field name is rejected**: `voiceConfig.preNamedVoice` → HTTP 400
  `Unknown name "preNamedVoice" at 'generation_config.speech_config.voice_config'`. Use `voice`.
- Persian is accepted; the model auto-detects language. No `languageCode` was needed.

## What exists in the app already (verified on disk)

- `data/network/GeminiClient.kt:70-73` `GenerationConfig` carries only `temperature` + `maxOutputTokens`.
- `data/network/GeminiClient.kt:190-192` `GeminiResponsePart` carries only `text`; `visibleTextOf`
  (`:409-413`) is `mapNotNull { it.text }`, so an audio part is dropped without trace.
- `data/network/GeminiClient.kt:640` reads `response.body?.string()` — never bytes.
- No `MediaPlayer`, `ExoPlayer` or `SoundPool` anywhere in `app/src/main`. The only audio output is
  `util/ChimePlayer.kt:293-318` (`AudioTrack`, `MODE_STATIC`, PCM-16 mono, its own synth, fixed rates).
- Auth header and route are already right: `AppNetworkManager.kt:25` `x-goog-api-key`, and the shared
  OkHttp client at `AppNetworkManager.kt:466-491` installs `antiSanctionDns` for **every** host, so a
  new call to `generativelanguage.googleapis.com` rides the same sanctioned-network route for free.
- Bytes-from-network precedent: `auth/CloudBackupEngine.kt:387-403` `response.body?.bytes()`.
- `PRD.md:63` §۴.۴ requires the spoken text to be **words, not digits** — the card already renders
  `ConversionResult.tomanWords` (`GlassComponents.kt:382`) and the button already passes it
  (`GlassComponents.kt:297` `onClick = { onSpeak(result.tomanWords) }`). Keep that string as the input.

## Design decisions (fixed, not open)

1. **Do not widen `GeminiClient`.** Its chat/vision lane works and is guarded by 892 tests; adding an
   audio mode to it means touching `GenerationConfig`, `GeminiResponsePart`, `visibleTextOf` and
   `executeCall` — four shared surfaces. A separate, small client is cheaper and cannot regress them.
2. The spoken text stays the words string. The API is a **voice**, not a second opinion about the
   amount: it never receives the digits alone and never re-derives a number.
3. Failure must be visible on the scan screen. A missing key, a dead route, a sanction block, a
   non-200, or a 200 with no audio part each end in a plain Persian sentence on that screen. Silent
   substitution of another voice is forbidden — see register row B-53, which removed exactly that.
4. Cache the audio in memory by (text, voice, model) so pressing the button twice does not spend the
   user's quota twice.
5. The device engine is no longer the primary path. Keep `SpeechHelper`'s existing availability state
   for the assistant lane; do not delete it in this round.

## Agent A — network lane (owns ONLY these files)

- new `app/src/main/java/com/rialkhan/app/data/network/GeminiSpeechClient.kt`
- new `app/src/test/java/com/rialkhan/app/data/network/GeminiSpeechClientTest.kt`

Requirements:
1. `suspend fun synthesize(apiKey: String, text: String, model: String = "gemini-3.8-flash-tts", voice: String = "Kore"): SpeechResult`
   where `SpeechResult` is a sealed type with `Ready(wav: ByteArray, mimeType: String)`,
   `NoKey`, `Blocked` (sanction/DNS), `Unreachable`, `Rejected(code, detail)`, `NoAudio`.
   Reuse the existing shared client from `AppNetworkManager` so the anti-sanction resolver applies;
   read the body with `bytes()` and parse `candidates[0].content.parts[*].inlineData{mimeType,data}`
   with `android.util.Base64` NOT available on the JVM — so put the base64 decode behind a small
   injectable function defaulting to `java.util.Base64`, so the parser is testable on a bare JVM.
2. Empty/blank `text` must return `NoAudio` without any network call.
3. In-memory cache keyed by `model|voice|text`, holding at most 3 entries.
4. Tests: the exact request JSON is asserted (field names `responseModalities`, `speechConfig`,
   `voiceConfig`, `voice` — the measured shape, not the doc's older one); a canned 200 body with an
   audio part yields `Ready` with the decoded bytes; a 200 with only a text part yields `NoAudio`;
   a 400 body yields `Rejected` carrying Google's own message; blank text performs no call.
   Every test runs on bare JVM: no Robolectric, no Android framework classes in the parsed path.

## Agent B — playback + the visible failure (owns ONLY these files)

- new `app/src/main/java/com/rialkhan/app/util/CloudVoicePlayer.kt`
- `app/src/main/java/com/rialkhan/app/util/SpeechHelper.kt`
- `app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt`
- new `app/src/test/java/com/rialkhan/app/util/CloudVoicePlayerTest.kt`

Requirements:
1. `CloudVoicePlayer` plays WAV bytes: write to `context.cacheDir/voice/<hash>.wav`, play with
   `MediaPlayer`, delete on completion, `release()` on destroy, and never leave a stale file behind
   when playback fails. Keep the pure decision (which file name, when to delete, is-speaking state
   transitions) in a JVM-testable seam, same style as `ChimePlayer.chimeOutcomeOf`.
2. Route the scan card's speak action through the cloud path first. Keep the chime before the speech
   where it already runs (`speakWithChime`), because `PRD.md:59-63` asks for the cue; a chime failure
   must never block the reading (that is already the rule in `SpeechHelper.kt:143-147`).
3. **The notice**: when the reading does not happen, the scan screen must say why, in Persian, on the
   card — reuse `NoticeBanner` with `NoticeTone.Blocked` and the existing tone vocabulary. The sentence
   must distinguish "no key saved", "no route to Google" and "Google answered but sent no audio".
   Do not hand-type long Persian prose in this file if you can reuse an existing constant; if you must
   author a new sentence, keep it short and say in your report that it needs the owner's wording
   approval (register row B-53 and the owner's standing instruction on plain wording).
4. Tests for the pure seams only (file naming, state transitions, which reason maps to which sentence).
   No Gradle, no device.

## Rules for both agents

- Never run Gradle or any build/test task; the controller owns builds and the handset.
- Touch only the files assigned above. `ScanScreen.kt` is B's alone.
- Do not print, copy or log any API key.
- Report what you changed as intent; the controller verifies against disk.
## Outcome, measured the same day after implementation (this supersedes the silence above)

The defect named under "Measured on the owner's handset today" is closed, and it was closed with a
witness on that handset: one press of the read-aloud control produced a chime `AudioTrack`, a
`MediaPlayer` owned by `com.rialkhan.app.rkdev`, a clean release three seconds later, an empty
`cacheDir/voice/` afterwards, no blocked notice on the card, and the owner's own confirmation,
verbatim: "اره صداش امد درست گفت" - it spoke, and it said it correctly. The full witness, including the two disagreeing
clock stamps and the list of what it does not prove, is section 6 of
`docs/reports/raw/receipt-accuracy-obstacle-card-2026-10-18.md`.

The silence measurement above is left in this document unchanged on purpose. It is the before-state
that justified every design decision below it, and it was true when it was taken: the Samsung engine
still has no Persian voice. What changed is that the reading no longer goes through it.
