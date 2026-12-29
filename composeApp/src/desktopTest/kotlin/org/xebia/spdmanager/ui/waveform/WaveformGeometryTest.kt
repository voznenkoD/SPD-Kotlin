package org.xebia.spdmanager.ui.waveform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WaveformGeometryTest {

    @Test
    fun `peaks capture the extremes of each column`() {
        // Four samples into two columns: column 0 sees [-0.5, 1.0], column 1 sees [-1.0, 0.25].
        val samples = listOf(-0.5f, 1.0f, -1.0f, 0.25f)

        val peaks = buildPeaks(samples, columns = 2)

        assertEquals(4, peaks.size)
        assertEquals(-0.5f, peaks[0], 0.0001f, "column 0 min")
        assertEquals(1.0f, peaks[1], 0.0001f, "column 0 max")
        assertEquals(-1.0f, peaks[2], 0.0001f, "column 1 min")
        assertEquals(0.25f, peaks[3], 0.0001f, "column 1 max")
    }

    @Test
    fun `decimation does not miss a transient inside a column`() {
        // A single spike surrounded by silence must survive decimation — this is exactly what the
        // old one-sample-per-column renderer dropped.
        val samples = MutableList(1000) { 0f }
        samples[137] = 0.9f

        val peaks = buildPeaks(samples, columns = 10)

        val maxima = (0 until 10).map { peaks[it * 2 + 1] }
        assertEquals(0.9f, maxima[1], 0.0001f, "spike should land in column 1")
        assertTrue(maxima.count { it > 0.5f } == 1, "spike must appear exactly once")
    }

    @Test
    fun `peaks handle more columns than samples`() {
        val samples = listOf(0.5f, -0.5f)

        val peaks = buildPeaks(samples, columns = 8)

        assertEquals(16, peaks.size)
        assertTrue(peaks.all { it.isFinite() }, "no sentinel values may leak out: ${peaks.toList()}")
    }

    @Test
    fun `empty samples produce a flat result`() {
        val peaks = buildPeaks(emptyList(), columns = 4)
        assertEquals(8, peaks.size)
        assertTrue(peaks.all { it == 0f })
    }

    @Test
    fun `path is empty for degenerate inputs`() {
        assertTrue(buildWaveformPath(emptyList(), 100f, 50f).isEmpty)
        assertTrue(buildWaveformPath(listOf(0.5f), 0f, 50f).isEmpty)
        assertTrue(buildWaveformPath(listOf(0.5f), 100f, 0f).isEmpty)
    }

    @Test
    fun `path stays within the drawing bounds`() {
        val samples = List(5000) { if (it % 2 == 0) 1f else -1f }

        val bounds = buildWaveformPath(samples, width = 800f, height = 160f).getBounds()

        assertTrue(bounds.left >= 0f, "left ${bounds.left}")
        assertTrue(bounds.right <= 800f, "right ${bounds.right}")
        assertTrue(bounds.top >= -0.01f, "top ${bounds.top}")
        assertTrue(bounds.bottom <= 160.01f, "bottom ${bounds.bottom}")
    }

    @Test
    fun `zoomed-in view draws a polyline through the samples`() {
        // Fewer samples than columns: the result must still span the full width rather than
        // collapsing into disconnected dots at the left edge.
        val samples = List(10) { it / 10f }

        val bounds = buildWaveformPath(samples, width = 400f, height = 100f).getBounds()

        assertTrue(bounds.width > 390f, "polyline should span the width, spanned ${bounds.width}")
    }
}
