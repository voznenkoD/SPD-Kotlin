package org.xebia.spdmanager.audio

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Band-limited sample-rate conversion using windowed-sinc interpolation.
 *
 * When downsampling, the sinc cutoff is lowered to the destination Nyquist so content above it is
 * filtered out instead of aliasing back into the audible range — the reason this is used rather
 * than plain linear interpolation.
 */
object Resampler {

    /** Sinc zero-crossings per side at the cutoff frequency; higher = sharper filter, more work. */
    private const val ZERO_CROSSINGS = 8

    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        require(fromRate > 0 && toRate > 0) { "Sample rates must be positive" }
        if (fromRate == toRate || input.isEmpty()) return input

        val ratio = toRate.toDouble() / fromRate
        val outLength = floor(input.size * ratio).toInt().coerceAtLeast(1)
        // Normalized cutoff relative to the SOURCE Nyquist: 1.0 when upsampling (no filtering
        // needed), < 1.0 when downsampling (anti-alias at the destination Nyquist).
        val cutoff = if (ratio < 1.0) ratio else 1.0
        val halfWidth = ceil(ZERO_CROSSINGS / cutoff).toInt()
        val windowSpan = 2 * halfWidth

        val output = FloatArray(outLength)
        for (i in 0 until outLength) {
            val center = i / ratio
            val first = floor(center).toInt() - halfWidth + 1
            var acc = 0.0
            var weightSum = 0.0
            for (tap in 0..windowSpan) {
                val index = first + tap
                val window = blackman(tap.toDouble() / windowSpan)
                val weight = window * sinc((center - index) * cutoff)
                // Out-of-range taps contribute zero signal but still count toward the weight sum,
                // which keeps unity gain in the body and fades cleanly at the edges.
                weightSum += weight
                if (index in input.indices) acc += weight * input[index]
            }
            output[i] = if (weightSum != 0.0) (acc / weightSum).toFloat() else 0f
        }
        return output
    }

    private fun sinc(x: Double): Double {
        if (x == 0.0) return 1.0
        val px = PI * x
        return sin(px) / px
    }

    /** Blackman window over 0..1. */
    private fun blackman(t: Double): Double =
        0.42 - 0.5 * cos(2 * PI * t) + 0.08 * cos(4 * PI * t)
}
