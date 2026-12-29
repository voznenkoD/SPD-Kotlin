package org.xebia.spdmanager.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ResamplerTest {

    private fun sine(frames: Int, rate: Int, frequency: Double, amplitude: Float = 0.5f) =
        FloatArray(frames) { (sin(2 * PI * frequency * it / rate) * amplitude).toFloat() }

    @Test
    fun `same rate returns the input untouched`() {
        val input = sine(100, 44100, 440.0)
        assertSame(input, Resampler.resample(input, 44100, 44100))
    }

    @Test
    fun `output length follows the rate ratio`() {
        val input = sine(48000, 48000, 440.0)
        val output = Resampler.resample(input, 48000, 44100)
        assertEquals(44100, output.size)
    }

    @Test
    fun `upsampling doubles the frame count`() {
        val input = sine(1000, 22050, 440.0)
        val output = Resampler.resample(input, 22050, 44100)
        assertEquals(2000, output.size)
    }

    @Test
    fun `tone keeps its amplitude and frequency`() {
        val rate = 48000
        val frames = rate
        val input = sine(frames, rate, 1000.0)
        val output = Resampler.resample(input, rate, 44100)

        val body = output.copyOfRange(2000, output.size - 2000)
        val peak = body.maxOf { abs(it) }
        assertTrue(peak in 0.45f..0.55f, "peak should stay near 0.5, got $peak")

        // A 1 kHz tone at 44.1 kHz crosses zero 2000 times per second; allow a small margin.
        var crossings = 0
        for (i in 1 until body.size) {
            if (body[i - 1] < 0f && body[i] >= 0f) crossings++
        }
        val expected = 1000.0 * body.size / 44100
        assertTrue(
            abs(crossings - expected) < expected * 0.02,
            "expected ~$expected positive zero crossings, got $crossings"
        )
    }

    @Test
    fun `downsampling attenuates content above the destination nyquist`() {
        val rate = 96000
        // 30 kHz is above the 22.05 kHz Nyquist of 44.1 kHz and must be filtered, not aliased.
        val input = sine(rate, rate, 30000.0)
        val output = Resampler.resample(input, rate, 44100)

        val body = output.copyOfRange(2000, output.size - 2000)
        val peak = body.maxOf { abs(it) }
        assertTrue(peak < 0.05f, "ultrasonic content should be suppressed, peak was $peak")
    }

    @Test
    fun `empty input is handled`() {
        assertEquals(0, Resampler.resample(FloatArray(0), 48000, 44100).size)
    }
}
