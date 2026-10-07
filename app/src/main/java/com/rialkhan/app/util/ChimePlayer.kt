package com.rialkhan.app.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * PRD.md §4.4 / DESIGN_SYSTEM.md §6 — synthesis maths for the pre-reading chime, kept free of
 * Android types so [ChimeBufferTest] can pin the waveform with plain JUnit.
 */
object ChimeSynth {

    /** DESIGN_SYSTEM.md §6 names these two frequencies verbatim; the chord is soft, not a beep. */
    const val LowHz: Float = 800f
    const val HighHz: Float = 1050f

    const val DefaultSampleRate: Int = 48_000
    const val DefaultDurationMs: Int = 320

    /** One delayed, attenuated copy of the dry chord — the "هاله اکو" halo of DESIGN_SYSTEM.md §6. */
    data class EchoTap(val delayMs: Float, val gain: Float)

    private const val MinSampleRate = 8_000
    private const val MaxSampleRate = 96_000
    private const val MinDurationMs = 20
    private const val MaxDurationMs = 5_000

    /**
     * Amplitude budget. Two unit sines can add to 2.0 and clip, so the dry chord is weighted
     * 0.40 + 0.30 (<= 0.70) and the echo taps add at most 0.42 x that (<= 0.994 of full scale).
     * The mix is then peak-normalised to exactly 0.85 FS — that last rescale is what actually
     * guarantees no sample leaves [-1, 1], whatever the tone weights are changed to later.
     */
    private const val LowGain = 0.40f
    private const val HighGain = 0.30f
    private const val FadeMs = 18f

    /** Bell-like taper: amplitude reaches 1/e after duration / DecayCycles. */
    private const val DecayCycles = 2.5f
    private const val TargetPeak = 0.85f
    private const val SilenceFloor = 1e-6f

    val EchoTaps: List<EchoTap> = listOf(EchoTap(55f, 0.30f), EchoTap(110f, 0.12f))

    /** Sample count for a request; rounded so [ChimeBufferTest] can assert the exact length. */
    fun sampleCount(sampleRate: Int, durationMs: Int): Int =
        (sampleRate.coerceIn(MinSampleRate, MaxSampleRate).toLong() *
            durationMs.coerceIn(MinDurationMs, MaxDurationMs) / 1000.0).roundToInt()

    /**
     * Mono float buffer in [-1, 1]: 800 Hz + 1050 Hz, decaying, windowed so both ends land on exact
     * zero (a non-zero edge is a click). Passing `echoTaps = emptyList()` yields the dry chord.
     */
    fun build(
        sampleRate: Int = DefaultSampleRate,
        durationMs: Int = DefaultDurationMs,
        lowHz: Float = LowHz,
        highHz: Float = HighHz,
        echoTaps: List<EchoTap> = EchoTaps,
    ): FloatArray {
        val rate = sampleRate.coerceIn(MinSampleRate, MaxSampleRate)
        val count = sampleCount(sampleRate, durationMs)
        if (count <= 0) return FloatArray(0)

        val windowSeconds = count.toDouble() / rate
        val tau = windowSeconds / DecayCycles
        val dry = FloatArray(count)
        for (i in 0 until count) {
            val t = i / rate.toDouble()
            val chord = LowGain * sin(2.0 * PI * lowHz * t) + HighGain * sin(2.0 * PI * highHz * t)
            dry[i] = (exp(-t / tau) * chord).toFloat()
        }

        // Taps read the *dry* signal, so the halo repeats the note instead of feeding back.
        val mixed = dry.copyOf()
        for (tap in echoTaps) addTap(mixed, dry, delaySamples(rate, tap.delayMs), tap.gain)

        val fade = max(1, (rate * FadeMs / 1000.0).roundToInt())
        var peak = 0f
        for (i in 0 until count) {
            val attack = if (i >= fade) 1f else sin(0.5 * PI * i / fade).toFloat()
            val release = if (count - 1 - i >= fade) 1f else sin(0.5 * PI * (count - 1 - i) / fade).toFloat()
            mixed[i] *= attack * release
            peak = max(peak, abs(mixed[i]))
        }

        // Loudness-normalise rather than trusting the analytic bound; silence stays silence.
        if (peak > SilenceFloor) {
            val scale = TargetPeak / peak
            for (i in 0 until count) mixed[i] *= scale
        }
        return mixed
    }

    /** Full-scale (-1..1) floats to PCM-16 frames for AudioTrack's short transfer. */
    fun toPcm16(samples: FloatArray): ShortArray = ShortArray(samples.size) { i ->
        (samples[i] * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    fun delaySamples(sampleRate: Int, delayMs: Float): Int =
        (sampleRate.coerceIn(MinSampleRate, MaxSampleRate) * delayMs / 1000.0).roundToInt()

    private fun addTap(target: FloatArray, source: FloatArray, delay: Int, gain: Float) {
        if (delay <= 0 || delay >= target.size) return
        for (i in delay until target.size) target[i] += gain * source[i - delay]
    }
}

/**
 * What one chime attempt did, as the audio system reported it. B-24: a cue this handset cannot play
 * used to leave only a code comment behind, so «پخش زنگ آزمایش» answered with silence and the user
 * could not tell a refusal of the audio system from a muted speaker.
 *
 * [Played] is the weakest claim the code can honestly make and it is worded that way: the track was
 * built, initialised, written and started. Nothing in this file knows whether a sound reached the
 * speaker — that half of B-11 is still a pair of ears, not a return value.
 */
sealed class ChimeOutcome {

    /** Nothing has been attempted since the process started, so there is nothing to report yet. */
    object NotAttempted : ChimeOutcome()

    /** The audio system accepted the cue and started it; volume and output route stay unknown. */
    object Played : ChimeOutcome()

    /** `getMinBufferSize` answered zero or less: no buffer for mono PCM-16 at the rates tried. */
    object NoBuffer : ChimeOutcome()

    /**
     * The track came back as `STATE_UNINITIALIZED` (0), or with a value the platform does not define,
     * so there was nothing to write into. A MODE_STATIC track's `STATE_NO_STATIC_DATA` (2) is not
     * this outcome: its buffer is initialised and simply waits for the write that follows construction.
     */
    object NotInitialised : ChimeOutcome()

    /** The synthesiser handed over zero frames, so there was no cue to play at all. */
    object EmptyCue : ChimeOutcome()

    /** Something threw on the way. Only the class name travels — never the audio, a path or a message. */
    data class Failed(val throwableName: String) : ChimeOutcome()

    internal companion object {
        fun failedWith(throwable: Throwable): Failed =
            Failed(throwable.javaClass.simpleName.ifBlank { throwable.javaClass.name })
    }
}

/**
 * `AudioTrack.STATE_INITIALIZED` as a number, so [chimeOutcomeOf] needs no android class on its path
 * and a plain JVM test can reach the whole classification. The platform fixes this value at 1;
 * production only ever passes what it read off a real track.
 */
internal const val AUDIO_TRACK_INITIALIZED: Int = 1

/**
 * `AudioTrack.STATE_NO_STATIC_DATA` as a number, read off android.jar (platform android-37) and
 * measured on a phone rather than guessed: a MODE_STATIC track reports it right after `build()`,
 * because its buffer is initialised but holds no data until the write that follows construction.
 * It is therefore a usable state for this transfer mode, not a refusal.
 */
internal const val AUDIO_TRACK_NO_STATIC_DATA: Int = 2

/**
 * Whether a MODE_STATIC track built through AudioTrack.Builder can take the cue. Both
 * [AUDIO_TRACK_INITIALIZED] and [AUDIO_TRACK_NO_STATIC_DATA] mean the buffer is ready for the
 * `write` that follows construction, while STATE_UNINITIALIZED (0) and any value the platform does
 * not define mean it is not. Kept pure, like [chimeOutcomeOf], so a JVM test reaches it without any
 * android class on its path.
 */
internal fun trackIsUsable(state: Int): Boolean =
    state == AUDIO_TRACK_INITIALIZED || state == AUDIO_TRACK_NO_STATIC_DATA

/**
 * B-24 — the one rule that turns what the attempt measured into what the screen says, kept pure for
 * the same reason [com.rialkhan.app.ui.viewmodel.apiKeyStoreDecision] and
 * [com.rialkhan.app.auth.snapshotsToPrune] are: it is the only place these silent exits get a name.
 *
 * The order is the order the attempt reaches them — a throw outranks the numbers it left behind,
 * then zero frames, then the refused buffer, then the track whose state cannot take the write — and
 * [Played] is what remains when all four said yes. A null [minBuffer] means the attempt never
 * reached the buffer question; a null [state] means no track object was ever built.
 */
internal fun chimeOutcomeOf(
    frames: Int,
    minBuffer: Int?,
    state: Int? = null,
    throwable: Throwable? = null,
): ChimeOutcome = when {
    throwable != null -> ChimeOutcome.failedWith(throwable)
    frames <= 0 -> ChimeOutcome.EmptyCue
    minBuffer == null || minBuffer <= 0 -> ChimeOutcome.NoBuffer
    state == null || !trackIsUsable(state) -> ChimeOutcome.NotInitialised
    else -> ChimeOutcome.Played
}

/**
 * The line the voice sheet shows under the test button. null is the app admitting it has no
 * measurement, which is why the sheet renders nothing instead of guessing. [ChimeOutcome.Played]
 * reports what the code saw — the cue was accepted and started — and points at the volume without
 * claiming it, because a muted handset produces exactly this outcome too.
 */
internal fun chimeOutcomeMessageFa(outcome: ChimeOutcome): String? = when (outcome) {
    ChimeOutcome.NotAttempted -> null
    ChimeOutcome.Played ->
        "سیستم صدا زنگ را پذیرفت و پخش آن را آغاز کرد؛ اگر چیزی نشنیدید، بلندی صدا و خروجی صوت دستگاه را بررسی کنید."
    ChimeOutcome.NoBuffer ->
        "زنگ پخش نشد؛ سیستم صدا روی این دستگاه بافر نمی‌دهد."
    ChimeOutcome.NotInitialised ->
        "زنگ پخش نشد؛ کانال صوتی این دستگاه آماده نشد."
    ChimeOutcome.EmptyCue ->
        "زنگ پخش نشد؛ چیزی برای پخش ساخته نشد."
    is ChimeOutcome.Failed ->
        "زنگ پخش نشد؛ مسیر پخش خطا داد (${outcome.throwableName})."
}

/**
 * PRD.md §4.4 — plays [ChimeSynth]'s buffer as a short attention cue before a money reading.
 *
 * The chime is an enhancement, never a dependency: every failure path (no AudioTrack, unsupported
 * sample rate, rejected task, native error mid-playback) still swallows the fault and still fires
 * the completion callback, because a device that cannot chime must still read the amount out loud.
 * What changed for B-24 is only that the swallowed path is now *recorded*: the outcome of every
 * attempt lands in [lastAttempt], which is what the voice sheet reads.
 */
class ChimePlayer {

    /** Serialised so a queued reading cannot stack two AudioTracks on the same audio session. */
    private val playbackThread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "RialKhanChime").apply { isDaemon = true }
    }

    @Volatile
    private var cached: Pair<Int, FloatArray>? = null

    /** Non-blocking: returns as soon as the cue is queued. [onFinished] runs after it drains. */
    fun play(onFinished: () -> Unit) {
        try {
            playbackThread.execute {
                val outcome = runCatching { renderAndPlay() }
                    .getOrElse { ChimeOutcome.failedWith(it) }
                _lastAttempt.value = outcome
                // Fires on success *and* on every failure path: the cue must never gate the reading.
                runCatching(onFinished)
            }
        } catch (t: Throwable) {
            // The thread refused the task, so nothing ever reached the audio system. The reading
            // still runs; the screen gets the only truth this path has.
            _lastAttempt.value = ChimeOutcome.failedWith(t)
            onFinished()
        }
    }

    fun release() {
        playbackThread.shutdownNow()
        cached = null
    }

    /**
     * Every exit names itself through [chimeOutcomeOf]; none of them throws, and none of them stops
     * the caller's reading — [play] still runs [onFinished] after this returns, whatever it returned.
     */
    private fun renderAndPlay(): ChimeOutcome {
        // Every candidate rate answered `getMinBufferSize` with zero or less: the same refusal the
        // `minBuffer` check below reports, reached one step earlier.
        val rate = supportedSampleRate() ?: return ChimeOutcome.NoBuffer
        // Re-rendering ~15k sine calls per reading is pointless; the cue never changes.
        val samples = cached
            ?.takeIf { it.first == rate }
            ?.second
            ?: ChimeSynth.build(sampleRate = rate).also { cached = rate to it }
        val pcm = ChimeSynth.toPcm16(samples)
        if (pcm.isEmpty()) return chimeOutcomeOf(frames = pcm.size, minBuffer = null)

        val minBuffer = AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return chimeOutcomeOf(frames = pcm.size, minBuffer = minBuffer)

        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        // Media usage, so the cue sits at the same volume the TTS engine speaks at.
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(max(minBuffer, pcm.size * 2))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            val state: Int = track.state
            // A MODE_STATIC track is correctly STATE_NO_STATIC_DATA here: the buffer exists and the
            // write below fills it, so only a state that cannot take the write turns the cue away.
            if (!trackIsUsable(state)) {
                return chimeOutcomeOf(frames = pcm.size, minBuffer = minBuffer, state = state)
            }
            track.write(pcm, 0, pcm.size)
            track.play()
            awaitDrain(track, pcm.size, rate)
            runCatching { track.stop() }
            return chimeOutcomeOf(frames = pcm.size, minBuffer = minBuffer, state = state)
        } catch (t: Throwable) {
            // No chime on this device; the queued reading still happens — and the reason now
            // survives as the outcome the voice sheet shows, instead of only as this comment.
            return chimeOutcomeOf(frames = pcm.size, minBuffer = minBuffer, state = track?.state, throwable = t)
        } finally {
            track?.let { runCatching { it.release() } }
        }
    }

    /** Polls the playback head instead of sleeping blindly, with a hard cap so nothing hangs. */
    private fun awaitDrain(track: AudioTrack, frames: Int, rate: Int) {
        val deadline = System.currentTimeMillis() + frames.toLong() * 1000L / rate + 400L
        while (System.currentTimeMillis() < deadline) {
            val head = runCatching { track.playbackHeadPosition }.getOrDefault(frames)
            if (head >= frames) return
            try {
                Thread.sleep(15L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private fun supportedSampleRate(): Int? = CandidateSampleRates.firstOrNull { rate ->
        AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ) > 0
    }

    companion object {
        private val CandidateSampleRates = intArrayOf(ChimeSynth.DefaultSampleRate, 44_100)

        /**
         * B-24 — the outcome of the last finished attempt, written from the playback thread. It is a
         * companion handle, like T-22 made `SpeechHelper.currentVoiceAvailability` one, because the
         * voice sheet is mounted by the settings screen with neither a ViewModel nor a player in
         * scope; passing it in instead would have given the sheet a default value free to claim a
         * chime that never happened. One player exists in the process — the private `chime` of
         * [SpeechHelper] — and [release] deliberately leaves the last outcome standing: it reports
         * what the handset did, and a shutdown does not undo that.
         */
        private val _lastAttempt = MutableStateFlow<ChimeOutcome>(ChimeOutcome.NotAttempted)

        /** Read-only view of [_lastAttempt]; the only writer is [play], on the playback thread. */
        val lastAttempt: StateFlow<ChimeOutcome> = _lastAttempt.asStateFlow()
    }
}
