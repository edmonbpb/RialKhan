## 2026-10-04T07:31:37Z
You are Explorer 3 for Milestone 3 (Two-Way Voice Assistant & Audio State Machine) in the native Android app RialKhan (com.rialkhan.app).
Your working directory is: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_3\

Mandatory inputs to read:
- ORIGINAL_REQUEST.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
- PROJECT.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
- TASKS.md §3.4 and SPEC.md in repo root.

Your task:
Investigate and design the exact technical specification, classes, and state machines for:
1. `PersianVoiceManager` / Two-Way Voice Pipeline:
   - Android `TextToSpeech` wrapper:
     - Check for Persian language support (`Locale("fa")` or `Locale("fa", "IR")`).
     - High-clarity pronunciation of financial amounts (reading both Toman and Rial with half-toman nuances using `PersianNumberUtil`).
     - Fallback handling if Persian TTS engine is not installed on device (toast notification + prompt to install Google Speech Services / eSpeak, plus phonetic transliteration fallback).
   - Android `SpeechRecognizer` wrapper:
     - Intent configuration with `RecognizerIntent.LANGUAGE_MODEL_FREE_FORM`, `EXTRA_LANGUAGE = "fa-IR"`, `EXTRA_PARTIAL_RESULTS = true`.
     - Error handling (ERROR_NO_MATCH, ERROR_AUDIO, permission denied).
2. Voice Conversation State Machine:
   - States: `IDLE`, `LISTENING`, `PROCESSING`, `SPEAKING`, `ERROR`.
   - Continuous 2-way conversation loop: User speaks -> STT transcribes -> Gemini answers -> TTS speaks answer -> auto-listen for next query (with pause/cancel controls).
   - Real-time audio amplitude / RMS dB extraction for waveform visualizer in Jetpack Compose UI.
3. Architecture & Coroutine/Flow integration:
   - StateFlow exposure for Compose UI (`VoiceState`, `rmsAmplitude: Float`, `recognizedText: String`).
   - Clean lifecycle management (stopping speech and releasing resources on screen exit).

Deliver your findings in `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_3\handoff.md` and send a completion message back.
