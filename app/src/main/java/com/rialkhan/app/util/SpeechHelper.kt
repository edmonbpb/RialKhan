package com.rialkhan.app.util

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.rialkhan.app.domain.engine.PersianNumberUtil
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import java.util.Locale

/**
 * TASKS.md §3.3 — the two-way Persian voice engine.
 *
 * Speech is deliberately read from the *wording* string rather than the digits: Android's
 * `Locale("fa")` engine reads Latin digits in English order, so handing it `1250000000`
 * produces a wrong amount, which is the one failure mode this app cannot afford.
 */
class SpeechHelper(context: Context) {

    private val appContext = context.applicationContext

    private var engine: TextToSpeech? = null
    private var ttsReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _voiceAvailability = MutableStateFlow(VoiceAvailability.NotChecked)
    val voiceAvailability: StateFlow<VoiceAvailability> = _voiceAvailability.asStateFlow()

    enum class VoiceAvailability { NotChecked, Unavailable, PersianReady, FallbackLanguage }

    init {
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                // fa-IR is not guaranteed on stock AOSP; fall back without crashing the screen.
                val result = engine?.setLanguage(PersianLocale)
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                _voiceAvailability.value = when {
                    ttsReady -> VoiceAvailability.PersianReady
                    else -> {
                        engine?.setLanguage(Locale("ar"))
                        VoiceAvailability.FallbackLanguage
                    }
                }
                engine?.setOnUtteranceProgressListener(progressListener)
            } else {
                _voiceAvailability.value = VoiceAvailability.Unavailable
            }
        }
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            _isSpeaking.value = true
        }

        override fun onDone(utteranceId: String?) {
            _isSpeaking.value = false
        }

        @Deprecated("Required by the platform API on API 24")
        override fun onError(utteranceId: String?) {
            _isSpeaking.value = false
        }
    }

    /** Speaks a Rial amount by converting it to Persian words first. */
    fun speakAmount(rialAmount: Long, utteranceId: String = "amount") {
        val wholeToman = rialAmount % 10L == 0L
        val value = if (wholeToman) rialAmount / 10L else rialAmount
        speak(PersianNumberUtil.numberToPersianWords(value) + if (wholeToman) " تومان" else " ریال", utteranceId)
    }

    fun speak(text: String, utteranceId: String = "speech") {
        if (text.isBlank()) return
        if (!ttsReady) {
            _voiceAvailability.value = VoiceAvailability.Unavailable
            return
        }
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stop() {
        engine?.stop()
        _isSpeaking.value = false
    }

    fun setRate(rate: Float) {
        engine?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
    }

    /** Cold-flow variant used by [LiveVoiceManager]; emits each transcript and cancels on close. */
    fun transcriptFlow(onLevel: (Float) -> Unit = {}): Flow<String> = callbackFlow {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            close(VoiceInputUnavailableException())
            return@callbackFlow
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, PersianTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                // Recognizer reports roughly -2..10 dB; normalise for the waveform renderer.
                onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) {
                close(VoiceInputException("صدای شما شناسایی نشد (کد $error)"))
            }

            override fun onResults(results: Bundle?) {
                results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.let { trySend(PersianNumberUtil.toEnglishDigits(it)) }
                close()
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer.startListening(intent)
        awaitClose {
            recognizer.cancel()
            recognizer.destroy()
        }
    }

    fun shutdown() {
        engine?.stop()
        engine?.shutdown()
        engine = null
        ttsReady = false
    }

    companion object {
        val PersianLocale = Locale("fa", "IR")
        const val PersianTag = "fa-IR"
        const val RECOGNITION_TIMEOUT_SECONDS = 20L
    }
}

class VoiceInputException(message: String) : Exception(message)
class VoiceInputUnavailableException : Exception("تشخیص گفتار روی این دستگاه در دسترس نیست")
