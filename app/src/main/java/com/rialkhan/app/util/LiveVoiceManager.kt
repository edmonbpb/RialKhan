package com.rialkhan.app.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/** Phases of the hands-free loop, so the UI can label and animate each one distinctly. */
enum class LiveVoicePhase { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * SPEC.md §1 — the continuous voice conversation engine behind AssistantScreen's
 * Live Voice Mode (TASKS.md §5.3): dictation in Persian, answer spoken back, ear open again.
 *
 * One turn at a time is ever in flight; a new utterance cannot start while the assistant is
 * still answering, which is what stops the recognizer and TTS from feeding each other.
 */
class LiveVoiceManager(
    private val speech: SpeechHelper,
    private val scope: CoroutineScope,
    private val askAssistant: suspend (String) -> String?,
) {

    private val _phase = MutableStateFlow(LiveVoicePhase.IDLE)
    val phase: StateFlow<LiveVoicePhase> = _phase.asStateFlow()

    private val _lastTranscript = MutableStateFlow<String?>(null)
    val lastTranscript: StateFlow<String?> = _lastTranscript.asStateFlow()

    private val _lastAnswer = MutableStateFlow<String?>(null)
    val lastAnswer: StateFlow<String?> = _lastAnswer.asStateFlow()

    /** Normalised microphone level in 0f..1f, consumed by the waveform animation. */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var turnJob: Job? = null
    private var running = false

    val isActive: Boolean get() = running

    fun start() {
        if (running) return
        running = true
        _error.value = null
        scheduleTurn()
    }

    fun stop() {
        running = false
        turnJob?.cancel()
        turnJob = null
        speech.stop()
        _phase.value = LiveVoicePhase.IDLE
        _level.value = 0f
    }

    private fun scheduleTurn() {
        if (!running) return
        _phase.value = LiveVoicePhase.LISTENING
        turnJob = scope.launch {
            val transcript = speech.transcriptFlow { level -> _level.value = level }
                .catch { cause ->
                    _error.value = cause.localizedMessage ?: "دسترسی به میکروفون ممکن نشد"
                }
                .firstOrNull()

            if (!running) return@launch

            if (transcript.isNullOrBlank()) {
                // Back off before reopening the mic so a persistent recognizer error
                // cannot turn the loop into a hot retry.
                if (running) {
                    kotlinx.coroutines.delay(RETRY_BACKOFF_MS)
                    scheduleTurn()
                }
                return@launch
            }

            _lastTranscript.value = transcript
            _level.value = 0f
            _phase.value = LiveVoicePhase.THINKING

            val answer = try {
                askAssistant(transcript)
            } catch (cause: Exception) {
                null
            }

            if (!running) return@launch

            if (answer.isNullOrBlank()) {
                _error.value = "پاسخی از دستیار دریافت نشد؛ اتصال یا کلید API را بررسی کنید."
            } else {
                _lastAnswer.value = answer
                _phase.value = LiveVoicePhase.SPEAKING
                speech.speak(answer, utteranceId = "live-answer")
                // Reopening the mic mid-answer makes the recognizer transcribe our own TTS.
                waitForTtsToFinish()
            }
            // T-23 — this re-arm is why the loop cannot be trusted to end by itself: nothing here
            // knows a screen went away, so `AssistantScreen` calls `stop` from its `onDispose` and
            // keeps a stop control visible in every non-idle phase.
            scheduleTurn()
        }
    }

    private suspend fun waitForTtsToFinish() {
        val deadline = System.currentTimeMillis() + MAX_TTS_WAIT_MS
        while (running && speech.isSpeaking.value && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(120)
        }
    }

    private companion object {
        const val RETRY_BACKOFF_MS = 700L
        const val MAX_TTS_WAIT_MS = 45_000L
    }
}
