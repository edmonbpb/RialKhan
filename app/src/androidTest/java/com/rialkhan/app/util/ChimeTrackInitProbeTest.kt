package com.rialkhan.app.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max

/**
 * B-30 — the AudioTrack probe. On the owner's SM-A155F `dumpsys audio` registers a player for our
 * uid/pid milliseconds after a press, yet the in-process [ChimePlayer] reads `track.state !=
 * STATE_INITIALIZED` for the same cue. That contradiction has never been measured, only asserted.
 *
 * This class builds the same cue the production path builds and reads back, for one combination of
 * transfer mode, sample rate, buffer strategy and usage pair at a time, whether the track
 * initialised. It fixes nothing and plays nothing: the numbers have to exist before the fix does.
 *
 * Why everything leaves through [Log] and not through assertions or return values: instrumented-test
 * stdout is absent from AGP's result XML, so a value not sent to `Log.i("ChimeProbe", ...)` is
 * unrecoverable once the process exits. The controller captures the run with
 * `adb logcat -c` before and `adb logcat -d -s ChimeProbe:V` after.
 *
 * No app state is touched. [AudioTrack.Builder] needs no `Context`, [AudioTrack.getMinBufferSize] is
 * static, and the cue comes from the pure [ChimeSynth] — so nothing here opens the database, calls
 * anything in `AppStateReset`, clears app data, or signs the owner out. The session survives the run.
 */
@RunWith(AndroidJUnit4::class)
class ChimeTrackInitProbeTest {

    /** The state the cell that just ran reported, kept for the assertions below. */
    private var stateOfThisCell: String = "none"

    /**
     * One probe pass per (mode x rate x buffer strategy x usage pair). The cell count is a guard, not a
     * finding: probe() returns 1 on every path, so it cannot fail. The three checks after it read the states
     * back — a state outside the platform set, no static cell reporting STATE_NO_STATIC_DATA (2), or no
     * stream cell reporting STATE_INITIALIZED (1) means the premise B-30 was closed on has moved. None of them
     * says anything about sound, which no code path here can observe.
     */
    @Test
    fun everyTrackConfigurationIsBuiltAndItsInitialStateLogged() {
        var logged = 0
        val seen = mutableListOf<Pair<String, String>>()

        for (mode in Modes) {
            for (rate in Rates) {
                // minBuffer and dataBytes depend only on the rate, so they are read once per rate and
                // reused across the modes and usages, never recomputed or guessed.
                val minBuffer = AudioTrack.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                // The byte length of the production cue at this rate, measured from the synthesiser
                // itself, so the requested buffer is the real figure ChimePlayer would ask for.
                val dataBytes = ChimeSynth.toPcm16(ChimeSynth.build(sampleRate = rate)).size * 2

                for (strategy in BufferStrategies) {
                    val requested = strategy.resolve(minBuffer, dataBytes)
                    for (usage in Usages) {
                        logged += probe(rate, mode, usage, minBuffer, requested)
                        seen += mode.label to stateOfThisCell
                    }
                }
            }
        }

        assertEquals(
            "the probe must log exactly one line per matrix cell before the numbers mean anything",
            Modes.size * Rates.size * BufferStrategies.size * Usages.size,
            logged,
        )

        // The three checks below are the ones that can actually fail, and they are the ones the
        // register leans on: `logged == cells` cannot fail, because probe() returns 1 on every path.
        val states = seen.map { it.second }.toSet()
        assertTrue(
            "a state outside {0,1,2,none} means the probe read something the platform does not define: " + states,
            states.all { it == "0" || it == "1" || it == "2" || it == "none" },
        )
        assertTrue(
            "B-30 rests on a static track reporting STATE_NO_STATIC_DATA (2); if no cell says 2 any " +
                "more, that premise has moved and the row must be re-measured: " + seen,
            seen.filter { it.first == Modes[0].label }.any { it.second == "2" },
        )
        assertTrue(
            "a stream track reporting 1 is the control that makes the 2 above meaningful: " + seen,
            seen.filter { it.first == Modes[1].label }.any { it.second == "1" },
        )
    }

    /**
     * Builds one track, logs its initial state, releases it. Returns 1 when the line was emitted.
     * `play()` is never called, so no track can be left running; the guarded stop in the finally is a
     * belt for the invariant rather than the mechanism that enforces it.
     */
    private fun probe(
        rate: Int,
        mode: Mode,
        usage: UsagePair,
        minBuffer: Int,
        requestedBuffer: Int,
    ): Int {
        var track: AudioTrack? = null
        var buildException = "none"
        // Captured inside the try, before the finally releases the track: the measurement is the
        // state at build time, and reading `state` after `release()` would report a torn-down handle.
        var stateToken = "none"
        try {
            track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(usage.usage)
                            .setContentType(usage.contentType)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(requestedBuffer)
                    .setTransferMode(mode.value)
                    .build()
            } catch (t: Throwable) {
                buildException = t.javaClass.simpleName.ifBlank { t.javaClass.name }
                null
            }
            // state is the platform STATE_INITIALIZED number when the track exists, "none" after a
            // throw; buildException carries the throwable class name only, never a message or a path.
            stateToken = track?.state?.toString() ?: "none"
        } finally {
            track?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
        }

        stateOfThisCell = stateToken
        Log.i(
            TAG,
            "rate=$rate mode=${mode.label} usage=${usage.label} minBuffer=$minBuffer " +
                "requestedBuffer=$requestedBuffer state=$stateToken buildException=$buildException",
        )
        return 1
    }

    private companion object {
        const val TAG = "ChimeProbe"

        /** 48000 = ChimeSynth.DefaultSampleRate, 44100 = the second entry of CandidateSampleRates
         *  (ChimePlayer.kt:331); 22050 and 16000 widen the probe below both production candidates. */
        val Rates = intArrayOf(ChimeSynth.DefaultSampleRate, 44_100, 22_050, 16_000)

        /** The two transfer modes: MODE_STATIC is what production builds, MODE_STREAM is the sibling. */
        val Modes = arrayOf(
            Mode(AudioTrack.MODE_STATIC, "static"),
            Mode(AudioTrack.MODE_STREAM, "stream"),
        )

        /** Exactly the reported minimum, and the production `max(min, dataBytes)` sizing. */
        val BufferStrategies = arrayOf(
            BufferStrategy("exactly-min") { min, _ -> min },
            BufferStrategy("max-min-data") { min, dataBytes -> max(min, dataBytes) },
        )

        /** Production pair, then the control that swaps only the usage while keeping sonification. */
        val Usages = arrayOf(
            UsagePair(
                "media",
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.CONTENT_TYPE_SONIFICATION,
            ),
            UsagePair(
                "assistance-sonification",
                AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
                AudioAttributes.CONTENT_TYPE_SONIFICATION,
            ),
        )
    }

    private data class Mode(val value: Int, val label: String)

    private data class UsagePair(val label: String, val usage: Int, val contentType: Int)

    private data class BufferStrategy(val label: String, val resolver: (Int, Int) -> Int) {
        fun resolve(minBuffer: Int, dataBytes: Int): Int = resolver(minBuffer, dataBytes)
    }
}
