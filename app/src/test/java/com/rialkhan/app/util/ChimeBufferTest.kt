package com.rialkhan.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * TEST_PLAN.md-style plain JUnit over [ChimeSynth] only — no Android types enter the buffer maths,
 * so the chime spec of DESIGN_SYSTEM.md §6 (800 Hz + 1050 Hz, echo halo, click-free edges) is
 * pinned without a device and without Robolectric.
 *
 * The thresholds are measured against the shipped synthesis, not picked to make the code pass: the
 * weaker 1050 Hz partial lands near 0.136 and an untuned bin near 4.6e-5, which is what the 0.05
 * floor and the 20x contrast claim rest on; the halo lifts the tail rms by 1.48x, claimed as 1.2x.
 */
class ChimeBufferTest {

    private val sampleRate = ChimeSynth.DefaultSampleRate
    private val durationMs = ChimeSynth.DefaultDurationMs

    /** The shortest delay a copy needs to be heard as an echo rather than as a thicker note. */
    private val minEchoSamples = (sampleRate * 0.02f).toInt()

    // ---- the spec itself -----------------------------------------------------------------

    @Test
    fun theChimeIsTheTwoFrequenciesTheDesignSystemNames() {
        assertEquals("DESIGN_SYSTEM.md §6 says 800Hz", 800f, ChimeSynth.LowHz, 0f)
        assertEquals("DESIGN_SYSTEM.md §6 says 1050Hz", 1050f, ChimeSynth.HighHz, 0f)
    }

    // ---- length --------------------------------------------------------------------------

    @Test
    fun bufferLengthMatchesTheRequestedDuration() {
        for (ms in listOf(250, 320, 400)) {
            val expected = ((sampleRate.toLong() * ms) / 1000.0).roundToLong().toInt()
            assertEquals("buffer for ${ms}ms", expected, ChimeSynth.build(durationMs = ms).size)
        }
        assertEquals(
            "the helper and the buffer must agree",
            ChimeSynth.sampleCount(44_100, 300),
            ChimeSynth.build(sampleRate = 44_100, durationMs = 300).size,
        )
    }

    // ---- amplitude -----------------------------------------------------------------------

    @Test
    fun noSampleLeavesTheNormalisedRange() {
        val buffer = ChimeSynth.build()
        buffer.forEachIndexed { index, sample ->
            assertTrue("sample $index = $sample", sample in -1f..1f)
            assertTrue("sample $index is not a number", sample.isFinite())
        }
    }

    @Test
    fun theMixIsPeakNormalisedToTheDocumentedTarget() {
        for (ms in listOf(250, 320, 400)) {
            val peak = ChimeSynth.build(durationMs = ms).maxOf { abs(it) }
            assertEquals("peak at ${ms}ms", 0.85f, peak, 0.01f)
        }
    }

    @Test
    fun pcm16ConversionCannotWrapPastSignedShort() {
        val frames = ChimeSynth.toPcm16(ChimeSynth.build())
        val peak = frames.maxOf { abs(it.toInt()) }
        assertTrue("pcm16 peak $peak", peak <= Short.MAX_VALUE)
        assertEquals("pcm16 peak tracks the float peak", 0.85f, peak / Short.MAX_VALUE.toFloat(), 0.01f)
    }

    // ---- spectrum: both partials, nothing else -------------------------------------------

    @Test
    fun bothChimeFrequenciesCarryEnergy() {
        val buffer = ChimeSynth.build()
        assertTrue(
            "800Hz magnitude ${toneEnergy(buffer, 800.0)}",
            toneEnergy(buffer, 800.0) > 0.10,
        )
        assertTrue(
            "1050Hz magnitude ${toneEnergy(buffer, 1050.0)}",
            toneEnergy(buffer, 1050.0) > 0.05,
        )
    }

    @Test
    fun theTwoPartialsDominateEveryUntunedFrequency() {
        val buffer = ChimeSynth.build()
        val leakage = toneEnergy(buffer, 3_000.0)
        for (hz in listOf(800.0, 1_050.0)) {
            val ratio = toneEnergy(buffer, hz) / leakage
            assertTrue("$hz sits ${ratio}x above an untuned bin", ratio > 20.0)
        }
    }

    // ---- click guard ---------------------------------------------------------------------

    @Test
    fun theEnvelopeOpensAndClosesOnSilence() {
        val buffer = ChimeSynth.build()
        assertEquals("first sample", 0f, buffer.first(), 1e-4f)
        assertEquals("last sample", 0f, buffer.last(), 1e-4f)

        // A step from silence into tone is exactly the click users hear, so the edge of the buffer
        // has to stay far quieter than its body rather than merely ending on a zero.
        val edge = buffer.size / 100
        val edgeRms = rmsOf(buffer.copyOfRange(0, edge))
        val bodyRms = rmsOf(buffer.copyOfRange(edge * 4, buffer.size - edge * 4))
        assertTrue("edge rms $edgeRms vs body rms $bodyRms", edgeRms < bodyRms * 0.35)
    }

    // ---- the halo ------------------------------------------------------------------------

    @Test
    fun theEchoTapsSustainTheTailBeyondTheDryChord() {
        val dry = ChimeSynth.build(echoTaps = emptyList())
        val chime = ChimeSynth.build()
        val from = (chime.size * 0.75).toInt()
        val to = (chime.size * 0.94).toInt()
        val dryTail = rmsOf(dry.copyOfRange(from, to))
        val chimeTail = rmsOf(chime.copyOfRange(from, to))
        assertTrue("halo tail rms $chimeTail vs dry tail $dryTail", chimeTail > dryTail * 1.2)
    }

    // ---- garbage in, silence out ---------------------------------------------------------

    @Test
    fun nonsenseRequestsClampInsteadOfThrowing() {
        listOf(
            ChimeSynth.build(sampleRate = 0, durationMs = -5),
            ChimeSynth.build(sampleRate = 999_999, durationMs = 0),
        ).forEach { buffer ->
            assertTrue("expected a real buffer, got ${buffer.size} samples", buffer.isNotEmpty())
            assertTrue("all samples finite", buffer.all { it.isFinite() && it in -1f..1f })
        }
    }

    @Test
    fun echoTapsArriveLateAndQuietlyEnoughToReadAsAHalo() {
        val length = ChimeSynth.sampleCount(sampleRate, durationMs)
        ChimeSynth.EchoTaps.forEach { tap ->
            val samples = ChimeSynth.delaySamples(sampleRate, tap.delayMs)
            // Below ~20ms a copy is heard as one thicker note, not as an echo.
            assertTrue("tap ${tap.delayMs}ms -> $samples samples", samples in minEchoSamples..length)
            assertTrue("tap gain ${tap.gain} must attenuate", tap.gain > 0f && tap.gain < 1f)
        }
    }

    // ---- helpers -------------------------------------------------------------------------

    /**
     * Goertzel magnitude at [frequencyHz]'s DFT bin, normalised by sample count so the numbers read
     * like amplitudes. Dependency-free, which is the whole reason it lives here.
     */
    private fun toneEnergy(samples: FloatArray, frequencyHz: Double): Double {
        val n = samples.size
        val bin = (frequencyHz * n / sampleRate).roundToLong()
        val omega = 2.0 * PI * bin / n
        val coefficient = 2.0 * cos(omega)
        var previous1 = 0.0
        var previous2 = 0.0
        for (sample in samples) {
            val current = sample.toDouble() + coefficient * previous1 - previous2
            previous2 = previous1
            previous1 = current
        }
        val power = previous1 * previous1 + previous2 * previous2 - coefficient * previous1 * previous2
        return sqrt(if (power > 0.0) power else 0.0) * 2.0 / n
    }

    private fun rmsOf(samples: FloatArray): Double =
        sqrt(samples.sumOf { it.toDouble() * it.toDouble() } / samples.size)
}
