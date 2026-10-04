package com.rialkhan.app.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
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
 * PRD.md §4.4 — plays [ChimeSynth]'s buffer as a short attention cue before a money reading.
 *
 * The chime is an enhancement, never a dependency: every failure path (no AudioTrack, unsupported
 * sample rate, rejected task, native error mid-playback) is swallowed and the completion callback
 * still fires, because a device that cannot chime must still read the amount out loud.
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
                runCatching { renderAndPlay() }
                // Fires on success *and* on every failure path: the cue must never gate the reading.
                runCatching(onFinished)
            }
        } catch (t: Throwable) {
            onFinished()
        }
    }

    fun release() {
        playbackThread.shutdownNow()
        cached = null
    }

    private fun renderAndPlay() {
        val rate = supportedSampleRate() ?: return
        // Re-rendering ~15k sine calls per reading is pointless; the cue never changes.
        val samples = cached
            ?.takeIf { it.first == rate }
            ?.second
            ?: ChimeSynth.build(sampleRate = rate).also { cached = rate to it }
        if (samples.isEmpty()) return
        val pcm = ChimeSynth.toPcm16(samples)

        val minBuffer = AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return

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
            if (track.state != AudioTrack.STATE_INITIALIZED) return
            track.write(pcm, 0, pcm.size)
            track.play()
            awaitDrain(track, pcm.size, rate)
            runCatching { track.stop() }
        } catch (t: Throwable) {
            // No chime on this device; the queued reading still happens.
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

    private companion object {
        val CandidateSampleRates = intArrayOf(ChimeSynth.DefaultSampleRate, 44_100)
    }
}
