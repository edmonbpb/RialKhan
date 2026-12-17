package com.rialkhan.app.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.rialkhan.app.domain.engine.PersianNumberUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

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

    /**
     * T-22 — one source, two names. [currentVoiceAvailability] is a second read-only handle on this
     * same flow and is what the voice sheet collects, because the sheet is mounted by the settings
     * screen with neither a ViewModel nor a helper in scope; an instance reader and the sheet
     * therefore cannot disagree about the engine. Writes go through [publish] only.
     */
    val voiceAvailability: StateFlow<VoiceAvailability> = _currentVoiceAvailability.asStateFlow()

    /** Single writer for [voiceAvailability] / [currentVoiceAvailability]. */
    private fun publish(availability: VoiceAvailability) {
        _currentVoiceAvailability.value = availability
    }

    private val chime = ChimePlayer()

    /**
     * The cloud voice lane of the 2026-10-18 contract: a take fetched from Google's voice service,
     * played instead of synthesised on the handset. The device engine is no longer the primary path for
     * the scan card — measured on the owner's SM-A155F, `com.samsung.SMT` has no Persian voice, so
     * [speak] returned before touching it and the press of «بلندخوانی مبلغ» produced no sound and no
     * reason. [readingOutcome] is that reason, and the card renders it.
     */
    private val cloudVoice = CloudVoicePlayer(appContext)

    /** The one outcome flow, read by the scan card; the only writers are [playCloudReading] and [speakCloudFirst]. */
    val readingOutcome: StateFlow<VoiceReadingOutcome> = cloudVoice.lastOutcome

    /**
     * The single place the network lane enters this file, and the reason it is a function handed in
     * rather than a call: `data/network/GeminiSpeechClient.kt` belongs to another lane, and this file
     * must not import it. The wiring step assigns a provider that fetches the take and returns it as a
     * [CloudVoiceAudio]. With nothing assigned, [speakCloudFirst] still reads the amount aloud through
     * the engine the device has — and publishes what that engine answers rather than going quiet, which
     * is the half of the defect the register cannot let come back.
     */
    var cloudAudioSource: (suspend (String) -> CloudVoiceAudio)? = null

    /** Runs the provider off the main thread; the player is built when the answer comes back to it. */
    private val cloudScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** `TextToSpeech` is initialised on the main looper, so the deferred reading returns to it. */
    private val mainThread = Handler(Looper.getMainLooper())

    /** Bumped by [stop] so a reading still queued behind the chime is dropped, not spoken. */
    private val readingSequence = AtomicInteger()

    @Volatile
    private var pitchValue = DefaultPitch

    /** Pitch actually in force; readable before the engine exists, so the sheet never lies. */
    val pitch: Float get() = pitchValue

    /**
     * What the engine really reported, in the words the initialisation callback uses:
     * `Unavailable` means no usable `TextToSpeech` engine at all, while `FallbackLanguage` means an
     * engine initialised fine but it has no fa-IR voice, so [speak] still stays quiet. T-22 turned
     * these two into different on-screen advice, so they must not be collapsed.
     */
    enum class VoiceAvailability { NotChecked, Unavailable, PersianReady, FallbackLanguage }

    init {
        // T-22 — a helper that has not heard back from the engine yet must not inherit the answer
        // the previous one published.
        publish(VoiceAvailability.NotChecked)
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                // fa-IR is not guaranteed on stock AOSP; fall back without crashing the screen.
                val result = engine?.setLanguage(PersianLocale)
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                // B-53 — this branch used to answer a refused fa-IR by calling `setLanguage` with an
                // Arabic locale, under a state name the UI reads as "no Persian voice". `ttsReady` is
                // false here, so [speak] returns before the engine is ever touched: the substitution
                // could not be heard, it could only be *claimed*. Taken out — the engine is left on
                // whatever it reported, and the state says in words what is missing instead of
                // quietly answering in another language. A silent substitution is the class this
                // register has closed repeatedly (B-49, B-43, B-45).
                publish(
                    if (ttsReady) VoiceAvailability.PersianReady else VoiceAvailability.FallbackLanguage
                )
                engine?.setOnUtteranceProgressListener(progressListener)
                // The sheet can set a pitch before this callback runs; apply what was asked for.
                engine?.setPitch(pitchValue)
            } else {
                publish(VoiceAvailability.Unavailable)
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

    fun speak(text: String, utteranceId: String = "speech") {
        if (text.isBlank()) return
        if (!ttsReady) {
            // T-22 — this used to stamp `Unavailable` over whatever the callback already learned, so
            // a device with a working engine but no Persian voice was told to go install an engine it
            // had. A state that already explains itself is kept; only a genuinely missing engine is
            // reported as missing.
            val alreadyExplained = voiceAvailability.value == VoiceAvailability.FallbackLanguage ||
                voiceAvailability.value == VoiceAvailability.NotChecked
            if (!alreadyExplained) publish(VoiceAvailability.Unavailable)
            return
        }
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    /**
     * PRD.md §4.4 — the attention cue, then the reading. The chime plays to completion first so a
     * low-vision or elderly user knows speech is about to start; a device that cannot produce the
     * chime still gets the reading, because the cue is an enhancement and never a gate.
     */
    fun speakWithChime(text: String, utteranceId: String = "chimed-reading") {
        if (text.isBlank() || !ttsReady) {
            speak(text, utteranceId)
            return
        }
        val token = readingSequence.incrementAndGet()
        chime.play {
            mainThread.post {
                if (token == readingSequence.get()) speak(text, utteranceId)
            }
        }
    }

    /** The voice sheet's test button: the cue on its own, with no reading attached to it. */
    fun playChime(onFinished: () -> Unit = {}) = chime.play(onFinished)

    /**
     * The scan card's reading, cloud first: the cue, then the voice the [cloudAudioSource] fetches.
     *
     * The cue keeps [speakWithChime]'s guarantee — [ChimePlayer.play] hands its completion back on
     * every failure path, so a handset that cannot chime still gets its reading.
     *
     * A reading that does not happen is never left unexplained: whatever this path ends as lands on
     * [readingOutcome], which is what the card shows under the amount.
     */
    fun speakCloudFirst(text: String) {
        if (text.isBlank()) return
        val source = cloudAudioSource
        if (source == null) {
            // No cloud voice has been handed to this helper, so the words go to the engine the device
            // already has. What that engine answers is published before the cue, because on the handset
            // this contract was written for the answer was a return out of [speak] with nothing said.
            cloudVoice.publish(
                if (ttsReady) VoiceReadingOutcome.DeviceAccepted
                else VoiceReadingOutcome.DeviceRefused(voiceAvailability.value),
            )
            speakWithChime(text)
            return
        }
        val token = readingSequence.incrementAndGet()
        cloudScope.launch {
            val audio = try {
                source(text)
            } catch (thrown: Throwable) {
                // The voice lane threw instead of naming a reason. The name of what threw is all this
                // path knows, and it is the only thing the card is allowed to say.
                cloudVoice.publish(voiceReadingOutcomeOf(throwable = thrown))
                return@launch
            }
            // A stop() or a newer reading during the fetch invalidates this one, exactly as it does a
            // reading still queued behind its cue.
            if (token == readingSequence.get()) playCloudReading(text, audio)
        }
    }

    /**
     * The bytes-in entry the contract names: the caller owns the fetch, this file owns the playing.
     *
     * A refusal is recorded and *not* played, and no other voice is substituted for it — the same rule
     * that took the silent language swap out of the engine path. The cue runs first only when there is a
     * take to play, because a cue announces a reading and announcing one that will not come is a worse
     * promise than no cue at all.
     */
    fun playCloudReading(text: String, audio: CloudVoiceAudio) {
        if (text.isBlank()) {
            cloudVoice.publish(voiceReadingOutcomeOf(payloadBytes = 0))
            return
        }
        when (audio) {
            is CloudVoiceAudio.Ready -> {
                val token = readingSequence.incrementAndGet()
                chime.play {
                    mainThread.post {
                        if (token == readingSequence.get()) cloudVoice.play(audio.wav)
                    }
                }
            }

            is CloudVoiceAudio.Refused ->
                cloudVoice.publish(voiceReadingOutcomeOf(failure = audio.failure))
        }
    }

    fun stop() {
        // Invalidates any reading still queued behind its chime, so "stop" really means stop.
        readingSequence.incrementAndGet()
        engine?.stop()
        // The same word means the same thing for a take already in the player, or the card would go on
        // claiming a reading the user just cancelled.
        cloudVoice.stop()
        _isSpeaking.value = false
    }

    fun setRate(rate: Float) {
        engine?.setSpeechRate(rate.coerceIn(MinRate, MaxRate))
    }

    /** Same contract as [setRate], with the value remembered so [pitch] is readable early. */
    fun setPitch(pitch: Float) {
        pitchValue = pitch.coerceIn(MinPitch, MaxPitch)
        engine?.setPitch(pitchValue)
    }

    /** Cold-flow variant used by [LiveVoiceManager]; emits each transcript and cancels on close. */
    fun transcriptFlow(onLevel: (Float) -> Unit = {}): Flow<String> = callbackFlow {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            close(VoiceInputUnavailableException())
            return@callbackFlow
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        // B-40 — the engine's own verdict, kept so a `onResults` that arrives after an `onError` in
        // the same session cannot be passed off as a complete result. Listener callback order is
        // engine-defined, so this cannot be assumed away.
        var engineReportedError: Int? = null
        // B-39/B-58 — the loudest frame this session reported, so a result that never carried a
        // speech peak can be refused as noise-floor rather than sent to the conversation.
        var peakRmsDb: Float? = null
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, PersianTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                if (peakRmsDb == null || rmsdB > peakRmsDb!!) peakRmsDb = rmsdB
                // Recognizer reports roughly -2..10 dB; normalise for the waveform renderer.
                onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) {
                engineReportedError = error
                close(VoiceInputException("صدای شما شناسایی نشد (کد $error)"))
            }

            override fun onResults(results: Bundle?) {
                // B-40 — room murmur reached the conversation as the user's question because this
                // line handed `firstOrNull()` straight to `trySend` with no test on it at all. The
                // decision lives in [transcriptionRejection] so a plain JVM can judge it; what is
                // refused is closed *visibly*, through the same `VoiceInputException` channel the
                // voice panel already prints, because dropping audio without saying so is the defect
                // this file keeps being asked to stop producing.
                val words = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                val confidenceScore = results
                    ?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    ?.firstOrNull()
                    ?.takeUnless { it.isNaN() || it < 0f }
                when (val rejection = transcriptionRejection(words, engineReportedError, confidenceScore, peakRmsDb)) {
                    null -> {
                        trySend(PersianNumberUtil.toEnglishDigits(words))
                        close()
                    }

                    else -> close(VoiceInputException(transcriptionRejectionMessageFa(rejection)))
                }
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
        chime.release()
        // T-22 — after this there is no engine, so the sheet must stop promising a reading.
        publish(VoiceAvailability.Unavailable)
    }

    companion object {
        val PersianLocale = Locale.forLanguageTag("fa-IR")
        const val PersianTag = "fa-IR"
        const val RECOGNITION_TIMEOUT_SECONDS = 20L

        /** The slider bounds the voice sheet exposes; 1.0 is the engine's own default. */
        const val MinPitch = 0.5f
        const val MaxPitch = 2.0f
        const val DefaultPitch = 1.0f
        const val MinRate = 0.5f
        const val MaxRate = 2.0f

        /**
         * T-22 — the handle for readers that have no helper in scope: the voice sheet is mounted by
         * the settings screen without a ViewModel or a `SpeechHelper` reference, which is exactly how
         * «خوانش نمونه» ended up answering the user with silence and no explanation. It wraps the same
         * source as [voiceAvailability], so an instance reader and the sheet can never disagree about
         * the engine. [MainViewModel][com.rialkhan.app.ui.viewmodel.MainViewModel] owns the only helper
         * in the process, a new helper publishes `NotChecked` in its `init` and [shutdown] publishes
         * `Unavailable`, so this cannot outlive the engine it describes.
         */
        private val _currentVoiceAvailability = MutableStateFlow(VoiceAvailability.NotChecked)
        val currentVoiceAvailability: StateFlow<VoiceAvailability> = _currentVoiceAvailability.asStateFlow()
    }
}

class VoiceInputException(message: String) : Exception(message)
class VoiceInputUnavailableException : Exception("تشخیص گفتار روی این دستگاه در دسترس نیست")

/**
 * T-22 — the single place that decides what the voice sheet says about the engine, kept free of
 * Android and Compose so [VoiceAvailabilityHonestyTest] can pin it without a device; the sheet only
 * renders the answer. A non-null string is something the user must read *before* pressing anything,
 * `null` means the engine really can read aloud and nothing is claimed. `Unavailable` and
 * `FallbackLanguage` stay two sentences because the two fixes are different: install an engine, or
 * install the Persian voice onto the engine already there.
 */
fun voiceAvailabilityMessage(availability: SpeechHelper.VoiceAvailability): String? = when (availability) {
    SpeechHelper.VoiceAvailability.PersianReady -> null
    SpeechHelper.VoiceAvailability.NotChecked ->
        "موتور صدا هنوز آماده نشده است؛ چند لحظه دیگر دوباره بزنید."
    SpeechHelper.VoiceAvailability.Unavailable ->
        "موتور تبدیل نوشته به گفتار روی این دستگاه در دسترس نیست؛ در تنظیمات سیستم یک موتور گفتار نصب یا فعال کنید."
    SpeechHelper.VoiceAvailability.FallbackLanguage ->
        "موتور گفتار روی این دستگاه هست، اما صدای فارسی آن نصب نیست؛ بستهٔ زبان فارسی را در تنظیمات موتور گفتار بارگیری کنید."
}

/*
 * Removed 2026-10-19: `voiceReadingPossible` had no reader left. It answered "may this press
 * make a sound?", which was the sample-read button's question, and the owner ordered that
 * button gone because this app is online-only. The sibling `voiceAvailabilityMessage` stays:
 * the voice sheet still renders what the handset engine can do, and the amount itself is
 * voiced by Google with the user's own key.
 */

/**
 * B-59 — what this app can honestly say about the **recogniser** that will receive the microphone.
 *
 * A different type from [SpeechHelper.VoiceAvailability] on purpose, not a variant of it: that one is
 * read from the text-to-speech engine's `TextToSpeech.setLanguage` answer, which describes *speaking*.
 * The recogniser is a separate system service, and this app only hands it an Intent
 * ([SpeechHelper.transcriptFlow]); what it can learn beforehand is which services answer the recogniser
 * action and whether the framework reports a device-local engine, which is what [currentRecogniserRoute]
 * now reads. Deciding which engine actually answers is still the service's call, so the two kinds of
 * knowledge must not be merged — the register row for this defect was written by exactly that merge.
 *
 * `NotMeasured` is what [currentRecogniserRoute] holds when the platform gave no answer at all.
 * `TransportNotMeasured` is the state a question that came back answered *but unnamed* leaves the app in:
 * it knows a service exists, it cannot say where that service sends the audio.
 * `OnlineEngineAnswered` is the one route the app earns by asking: both platform answers agree, so the
 * wording is a function of a measured state, never a fact the app invents.
 *
 * No state here claims a device-local engine is present, and none ever will. The one public answer
 * about a locale's offline model, `SpeechRecognizer.checkRecognitionSupport`, arrives on a callback a
 * synchronous disclosure cannot wait for, so the value that named that claim has been removed rather
 * than left in the type as a road no function can reach: an unreachable state whose sentence says the
 * microphone works offline would tell a user the opposite of what this app is.
 */
enum class RecogniserRoute { NotMeasured, OnlineEngineAnswered, TransportNotMeasured }

/**
 * B-59 — the one sentence the app is allowed about an engine it never asked. It states the limit and
 * the possibility, and names no engine: the register's own warning is that naming Google's online
 * recogniser without a measurement replaces one unmeasured claim with another.
 */
internal const val RecogniserRouteUnknownFa =
    "این برنامه نمی‌پرسد سیستم کدام موتورِ تشخیص گفتار را انتخاب می‌کند؛ ممکن است صدای شما " +
        "از راهِ اینترنت فرستاده شود (fa-IR). "

/**
 * B-59 — wording for a route the app would only hold after measuring one: the online engine answered.
 * The sentence the register could quote from `logcat` (`NetworkSpeechRecognizer: Online recognizer`),
 * moved out of the sign-in door unchanged. It is a report of a measurement, not the app's default.
 */
internal const val RecogniserRouteOnlineFa =
    "میکروفون صدای شما را از راهِ اینترنت به سرویسِ تشخیص گفتارِ گوگل می‌فرستد " +
        "(Google online speech recognition / fa-IR). "

/**
 * B-39 — wording for a route the app *did* ask about and still cannot name: a recogniser outside the
 * packages this fleet measured was resolved, several candidates disagree about which one will answer, or
 * Google's service is installed while the platform also reports a device-local engine. It claims no
 * engine and no transport: the system decides which engine runs, and the audio may leave the phone. Both
 * clauses are this file's own — the platform-decides half of the offline-package sentence that used to
 * sit above this one, and the may-go-over-the-internet half of [RecogniserRouteUnknownFa] — copied
 * verbatim from those two constants and re-flowed into one literal, because a `const val`
 * cannot compose two others at runtime; no new Persian wording enters the app for a fact the app does
 * not have.
 */
internal const val RecogniserRouteTransportFa =
    "همان سرویسِ سیستم تصمیم می‌گیرد کدام موتورِ تشخیص گفتار کار کند؛" +
        " ممکن است صدای شما از راهِ اینترنت فرستاده شود (fa-IR)."

/**
 * B-59 — the voice lane's sentence for a route state, kept free of Android and Compose so a plain JVM
 * can judge it. Never null and never blank: a mic surface that has nothing to say about where the
 * audio goes is the silence this row was filed for, so the caller renders whatever comes back.
 */
fun recogniserRouteFa(route: RecogniserRoute): String = when (route) {
    RecogniserRoute.NotMeasured -> RecogniserRouteUnknownFa
    RecogniserRoute.OnlineEngineAnswered -> RecogniserRouteOnlineFa
    RecogniserRoute.TransportNotMeasured -> RecogniserRouteTransportFa
}

/**
 * B-39 — the "what still needs a Google account" sentence, built from the route state the app actually
 * holds.
 *
 * It was written for the full-screen sign-in door and stayed behind when that door was deleted
 * (2026-10-17, the app no longer locks itself): two unit tests read it, and its route half is the same
 * sentence the microphone surfaces show, which is the only place it can still be read.
 * [MicRouteDisclosureHonestyTest] pins the pair for every state; `HonestLoginCopyTest` pins what the
 * sentence may and may not claim.
 *
 * B-39 — the promise used to say that no data of any kind went to Google, and the handset said
 * otherwise: with no offline Persian package the sheet's audio is transcribed over the network
 * (`docs/reports/raw/qa-48-device-second-pass.txt`: `NetworkSpeechRecognizer: Online recognizer -
 * start listening`, next to `Failed to get language pack of required locale: error 12`).
 *
 * B-59 — that reading belongs to one handset on one day, so the app asks the platform for itself through
 * [currentRecogniserRoute] and says only what those answers support: where it cannot settle which engine
 * will run, it says that in words and warns that the audio may leave the phone. An unmeasured sentence
 * about where the audio goes is the same class of defect as the blanket promise this line used to carry.
 */
internal fun guestScopeNoteFa(route: RecogniserRoute): String =
    GUEST_SCOPE_LEAD_FA + recogniserRouteFa(route) + GUEST_DRIVE_NEEDS_SESSION_FA

/**
 * The lead clause. Rewritten once, and only once: the old one opened with «حالت مهمان» — a mode the
 * deleted door was the only way into, so keeping it would have the app describe a state nobody can
 * reach. Every word is this repo's own; what changed is that the sentence now says what the app holds
 * open, not what a mode grants.
 */
private const val GUEST_SCOPE_LEAD_FA = "هیچ بخشی از برنامه بدون حساب گوگل بسته نیست. "

/**
 * The tail clause, byte-for-byte the one the deleted door carried. Both halves are still true: the app
 * never writes a Drive backup without a session, and «ساخت فایل پشتیبان» in Settings is the backup that
 * works without one. One word in it is now older than the code it describes — «درِ گوگل» named the
 * full-screen door, and the way in today is the sign-in button inside Settings' own Drive card. Reworded
 * with the tail, not now: this line is pinned by tests that quote its bytes, and the dispatch that
 * removed the door asked for the lead clause and nothing else.
 */
private const val GUEST_DRIVE_NEEDS_SESSION_FA =
    "بارگذاری در گوگل درایو تنها چیزی است که به نشست گوگل نیاز دارد؛ تا درِ گوگل " +
        "پیکربندی نشده، همان پشتیبان را با «ساخت فایل پشتیبان» در تنظیمات می‌گیرید."

/**
 * B-39 — the speech packages this fleet has actually seen answer the recogniser action, copied from
 * `docs/reports/raw/t13-01-package-visibility.txt`, which ran `cmd package query-services -a
 * android.speech.RecognitionService` on the owner's SM-A155F (Android 16) and got two services back:
 * Google's `aiai` voice-search package and Google's TTS package.
 *
 * This is not a claim that every device binds one of them. It is the only set this app may call
 * "Google's" without guessing, so a package outside it is answered with the sentence that names no
 * engine — which is the discipline B-59 asks for: an engine is never named from memory.
 */
internal val GoogleRecogniserPackages = setOf(
    "com.google.android.apps.miphone.aiai",
    "com.google.android.apps.speech.tts.googletts",
)

/**
 * B-39 — the routing judgement, kept free of Android so [MicRouteDisclosureHonestyTest]
 * (`app/src/test/java/com/rialkhan/app/util/`) can drive it on the two inputs [currentRecogniserRoute]
 * actually produces: the package names of every service the device offers for the recogniser action, and
 * the framework's own answer about a device-local engine (`null` where the question cannot be asked).
 *
 * Each branch is one measurement, and no branch is a guess about the next:
 *  - `NotMeasured` — the resolver came back with nothing, so there is no answer to put into words.
 *  - `TransportNotMeasured` — a candidate outside [GoogleRecogniserPackages], several candidates that
 *    would answer with different packages, or Google's service while a device-local engine also exists.
 *    The app asked; what it heard does not license naming a route.
 *  - `OnlineEngineAnswered` — needs **both** halves on purpose. A Google package alone only says whose
 *    service is installed, not whether this session's audio leaves the handset; naming Google's online
 *    recogniser on that half alone is precisely the unmeasured claim B-59 was filed about. Only when the
 *    platform itself reports no device-local engine *and* every candidate is one of the measured Google
 *    packages is there nothing left that could answer from the device.
 *
 * No branch of this judgement reports a device-local model. The one public answer about a locale's
 * offline model is `SpeechRecognizer.checkRecognitionSupport`, which reports on a callback, and a
 * disclosure that has to be read *before* the microphone opens cannot wait for one — so that claim is
 * not in the type at all rather than sitting in it with no producer.
 */
fun recogniserRouteFor(
    recogniserPackages: List<String>,
    onDeviceEnginePresent: Boolean?,
): RecogniserRoute = when {
    recogniserPackages.isEmpty() -> RecogniserRoute.NotMeasured
    recogniserPackages.any { it !in GoogleRecogniserPackages } -> RecogniserRoute.TransportNotMeasured
    onDeviceEnginePresent == false -> RecogniserRoute.OnlineEngineAnswered
    else -> RecogniserRoute.TransportNotMeasured
}

/**
 * B-39 — every service the device offers for the recognition action, the same question
 * `cmd package query-services -a android.speech.RecognitionService` answers in the T-13 report. Default
 * flags on purpose: a disabled component is not one the platform can bind, so counting it would name a
 * route that never runs.
 *
 * The list can also come back empty on a device where the app has no visibility of recognition services
 * — the `<queries>` entry of `AndroidManifest.xml` is what buys it (T-13). That reads as
 * [RecogniserRoute.NotMeasured], never as "this device has no recogniser", which the app cannot tell.
 */
private fun recogniserServicePackages(context: Context): List<String> = try {
    context.packageManager
        .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        .mapNotNull { service -> service.serviceInfo?.packageName }
} catch (error: Exception) {
    // A package manager that refuses to answer leaves the app where it was before it asked.
    emptyList()
}

/**
 * B-39 — the framework's own verdict on whether a recogniser exists that works without leaving the
 * device, which is the second half of [recogniserRouteFor]. Asked only since API 31
 * (`Build.VERSION_CODES.S`); below that the question does not exist, so `null` means *unaskable*, not
 * *absent* — the difference is what stops an API 24 handset from being told its audio is going online.
 */
private fun onDeviceEnginePresent(context: Context): Boolean? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    } else {
        null
    }
} catch (error: Exception) {
    null
}

/**
 * B-59 — the only source of a route state in this app. It now asks the platform: which services answer
 * the recogniser action, and whether the framework reports a device-local engine. The answer is decided
 * by [recogniserRouteFor], which names a route only where both measurements agree; anywhere else the
 * honest fallback [RecogniserRoute.NotMeasured] or [RecogniserRoute.TransportNotMeasured] stands.
 *
 * The one route this function deliberately does not produce is any claim that a device-local model is
 * present, whose only public answer (`SpeechRecognizer.checkRecognitionSupport`) arrives on a callback
 * a synchronous disclosure cannot wait for; and no route is ever built from which engine answered the
 * *last* session — a session the user has not started yet is not a fact about the one they are about
 * to.
 */
fun currentRecogniserRoute(context: Context): RecogniserRoute = recogniserRouteFor(
    recogniserServicePackages(context),
    onDeviceEnginePresent(context),
)

/**
 * B-59 — what a surface that opens the microphone must show *before* the press. One line for every
 * route state, read from [currentRecogniserRoute], so the mic surfaces and [guestScopeNoteFa] cannot
 * drift into two different claims about the same audio.
 */
fun micRouteNoticeFa(context: Context): String = recogniserRouteFa(currentRecogniserRoute(context))

/**
 * B-40 / B-39 / B-58 — the refusals a bare JVM can decide: nothing recognised at all, a result the
 * engine had already errored on, and a result the engine heard without enough confidence or without a
 * speech peak (noise-floor).
 *
 * Measured with the voice sheet open (`docs/ISSUES.md` B-40, 2026-10-09): the conversation count went
 * 1 -> 2 -> 3 while nobody spoke, on two strings the engine built out of room murmur, both later
 * labelled as questions the user had asked. Murmur *spelled as words* is not separable from speech by
 * looking at the words, so the recogniser's own confidence score and the session's peak RMS are used
 * as the noise gate: a reported score below [MinimumConfidenceScore] or a reported peak below
 * [MinimumPeakRmsDb] refuses the result. When the device reports neither figure (`null`), short valid
 * speech is not blocked. Both thresholds are provisional and are calibrated on the owner's handset in
 * the remediation step 5; they are measured figures of the engine, not a guess about content.
 *
 * Left open, deliberately, for the owner: the register's other half — "only let a result through when
 * there is an active key to answer it" — cannot be enforced from this file, because the key lives
 * behind `askAssistant` in `MainViewModel.kt`, which this wave does not own. The same row offers a
 * third option no JVM can decide: not opening the microphone at all until an offline engine is
 * present.
 */
enum class TranscriptionRejection { NothingRecognised, EngineRefused, LowConfidenceOrNoise }

/** Below this engine-reported confidence the result is treated as noise. Provisional (0.45). */
internal const val MinimumConfidenceScore = 0.45f

/**
 * The recogniser reports roughly -2..10 dB (see onRmsChanged). A session whose loudest frame
 * never rose above 0 dB never carried a speech peak. Provisional; only applied when at least
 * one onRmsChanged callback arrived.
 */
internal const val MinimumPeakRmsDb = 0f

/**
 * `null` = these words may become the user's question. Anything else is a refusal the user has to be
 * shown: a dropped frame nobody reports is the same hidden-behaviour class as the silent chime (B-30)
 * and the silent reading (T-22).
 */
fun transcriptionRejection(
    rawTranscript: String?,
    engineErrorCode: Int?,
    confidenceScore: Float? = null,
    peakRmsDb: Float? = null,
): TranscriptionRejection? = when {
    engineErrorCode != null -> TranscriptionRejection.EngineRefused
    rawTranscript.isNullOrBlank() -> TranscriptionRejection.NothingRecognised
    confidenceScore != null && !confidenceScore.isNaN() && confidenceScore >= 0f && confidenceScore < MinimumConfidenceScore ->
        TranscriptionRejection.LowConfidenceOrNoise
    peakRmsDb != null && peakRmsDb < MinimumPeakRmsDb ->
        TranscriptionRejection.LowConfidenceOrNoise
    else -> null
}

/** B-40 — the clause both refusals owe the user: nothing reached the conversation. */
internal const val NothingReachedConversationFa = "چیزی به گفتگو فرستاده نشد"

/**
 * B-40 — the engine's own wording, reused verbatim from the `onError` sentence rather than retyped.
 * Carries its own trailing semicolon, so no Persian punctuation is typed into the templates below.
 */
internal const val SpeechNotRecognisedFa = "صدای شما شناسایی نشد؛"

/** B-40 — the other refusal: the engine had already called this session an error. Ends in a semicolon. */
internal const val EngineResultIncompleteFa = "موتور تشخیص گفتار نتیجهٔ کامل نداد؛"

/** B-39/B-58 — the refusal for a result the recogniser heard without enough confidence, or noise. */
internal const val LowConfidenceOrNoiseFa = "صدا با اطمینان کافی شنیده نشد یا نویز محیط بود؛"

/**
 * What the voice panel prints when [transcriptionRejection] refuses a result — the visible half of
 * B-40. `LiveVoiceManager` surfaces it through its `error` flow and `LiveVoicePanel` renders that flow
 * on the same line the engine's own error sentence already uses, so a refusal and an engine fault reach
 * the user the same way. Nothing here is logged instead of shown.
 */
fun transcriptionRejectionMessageFa(rejection: TranscriptionRejection): String = when (rejection) {
    TranscriptionRejection.NothingRecognised ->
        "$SpeechNotRecognisedFa $NothingReachedConversationFa."

    TranscriptionRejection.EngineRefused ->
        "$EngineResultIncompleteFa $NothingReachedConversationFa."

    TranscriptionRejection.LowConfidenceOrNoise ->
        "$LowConfidenceOrNoiseFa $NothingReachedConversationFa."
}

/**
 * B-53 — which control the voice sheet may offer for an engine state.
 *
 * The `FallbackLanguage` sentence has always ended by telling the user to load the Persian language
 * pack «در تنظیمات موتور گفتار», while nothing in the app opened that place — [VoiceCustomizationSheet]
 * built no Intent at all — so the app gave an instruction it never gave a way to follow. The selector
 * answers with the action a press would take, and `None` is reserved for a state that has nothing to
 * fix: an engine still coming up is not a fault, and a control for it would be noise.
 */
enum class VoiceSettingsAction { None, OpenTtsSettings }

fun voiceSettingsAction(availability: SpeechHelper.VoiceAvailability): VoiceSettingsAction =
    when (availability) {
        SpeechHelper.VoiceAvailability.PersianReady,
        SpeechHelper.VoiceAvailability.NotChecked,
        -> VoiceSettingsAction.None

        SpeechHelper.VoiceAvailability.Unavailable,
        SpeechHelper.VoiceAvailability.FallbackLanguage,
        -> VoiceSettingsAction.OpenTtsSettings
    }

/**
 * The system Text-to-speech page, where the engine is picked and each engine's own voices are
 * downloaded. AOSP publishes it under this action string; there is **no public framework constant**
 * for it — checked with `javap` over `android-36.1/android.jar` (this project's `compileSdk`), where
 * `android.speech.tts.TextToSpeech` exposes only `ACTION_TTS_QUEUE_PROCESSING_COMPLETED`, and
 * `RecognizerIntent` has no `ACTION_ACCESS_SETTINGS` either. The engine action
 * `TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA` does exist since API 1 but is deprecated at API 31
 * with `targetSdk = 36` here, and what it opens is engine-specific, so it is not chosen. The literal
 * below is the action the register itself names; whether this device answers it is a press, not a JVM
 * fact.
 */
const val TtsSettingsAction = "com.android.settings.TTS_SETTINGS"

/** B-53 — the sheet's control; the wording reuses «باز کردن» and «تنظیمات موتور گفتار» already shipped. */
internal const val OpenTtsSettingsLabelFa = "باز کردن تنظیمات موتور گفتار"

/**
 * B-53 — shown when the press found no such page. Mirrors the sentence `ScanScreen` already gives for
 * the same failure on the app-details page (`AppSettingsPageFailedFa`), because a control that does
 * nothing is worse than the text it replaced.
 */
internal const val TtsSettingsPageFailedFa = "صفحهٔ تنظیماتِ موتور گفتار روی این دستگاه باز نشد؛ بستهٔ زبان فارسی را در تنظیمات سیستم بارگیری کنید."
