package org.xebia.spdmanager.ui.waveform

import androidx.compose.ui.graphics.Path

/**
 * Per-column amplitude extremes: `peaks[2 * i]` is the minimum and `peaks[2 * i + 1]` the maximum
 * sample in column `i`. Decimating to min/max pairs is what makes the waveform both cheap to draw
 * (one path, two points per column) and accurate — picking a single sample per column, as the old
 * renderer did, aliases badly because it discards every other sample in the column.
 */
fun buildPeaks(samples: List<Float>, columns: Int): FloatArray {
    require(columns > 0) { "columns must be positive" }
    val peaks = FloatArray(columns * 2)
    if (samples.isEmpty()) return peaks

    for (column in 0 until columns) {
        val from = (column.toLong() * samples.size / columns).toInt()
        val to = ((column + 1).toLong() * samples.size / columns).toInt().coerceAtLeast(from + 1)
        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        for (i in from until to.coerceAtMost(samples.size)) {
            val sample = samples[i]
            if (sample < min) min = sample
            if (sample > max) max = sample
        }
        if (min > max) {
            // Column fell past the end of the sample data (possible on the final column only).
            val fallback = samples[samples.size - 1]
            min = fallback
            max = fallback
        }
        peaks[column * 2] = min
        peaks[column * 2 + 1] = max
    }
    return peaks
}

/**
 * Builds the waveform outline as a single [Path].
 *
 * When there are more samples than pixel columns the path is a set of vertical min/max bars; when
 * the view is zoomed in far enough that columns outnumber samples, bars would degenerate to
 * disconnected dots, so a polyline through the samples is drawn instead.
 */
fun buildWaveformPath(samples: List<Float>, width: Float, height: Float): Path {
    val path = Path()
    if (samples.isEmpty() || width <= 0f || height <= 0f) return path

    val midY = height / 2f
    val columns = width.toInt().coerceAtLeast(1)

    if (samples.size <= columns) {
        val stepX = if (samples.size > 1) width / (samples.size - 1) else width
        path.moveTo(0f, midY - samples[0] * midY)
        for (i in 1 until samples.size) {
            path.lineTo(i * stepX, midY - samples[i] * midY)
        }
        return path
    }

    val peaks = buildPeaks(samples, columns)
    for (column in 0 until columns) {
        val x = column.toFloat()
        val top = midY - peaks[column * 2 + 1] * midY
        val bottom = midY - peaks[column * 2] * midY
        path.moveTo(x, top)
        // A zero-height bar draws nothing, so give silent columns a hairline to keep the centre
        // line continuous.
        path.lineTo(x, if (bottom == top) bottom + 0.5f else bottom)
    }
    return path
}
