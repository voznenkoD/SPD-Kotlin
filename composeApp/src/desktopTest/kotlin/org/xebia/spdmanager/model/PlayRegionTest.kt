package org.xebia.spdmanager.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayRegionTest {
    private fun wave(start: Int, end: Int) = Wave(1, "W", "00/W.wav", 0, 1200, 4, 1, start, end)

    private fun assertRegion(start: Int?, end: Int?, region: PlayRegion) {
        assertEquals(start, region.start)
        assertEquals(end, region.end)
    }

    @Test
    fun `zero means not set and falls back to the file bounds`() {
        val region = PlayRegion.resolve(0, 0, 1000)
        assertRegion(null, null, region)
        assertEquals(0, region.firstFrame)
        assertEquals(1000, region.endFrame)
        assertNull(region.startFraction)
        assertNull(region.endFraction)
    }

    @Test
    fun `valid points are used`() {
        val region = PlayRegion.resolve(250, 750, 1000)
        assertRegion(250, 750, region)
        assertEquals(0.25f, region.startFraction)
        assertEquals(0.75f, region.endFraction)
        assertRegion(null, 1000, PlayRegion.resolve(0, 1000, 1000))
        assertRegion(250, null, PlayRegion.resolve(250, 0, 1000))
    }

    @Test
    fun `invalid points are treated as not set`() {
        assertRegion(250, null, PlayRegion.resolve(250, 1001, 1000))
        assertRegion(null, 500, PlayRegion.resolve(500, 500, 1000))
        assertRegion(null, 500, PlayRegion.resolve(600, 500, 1000))
        assertRegion(null, null, PlayRegion.resolve(1000, 0, 1000))
        assertRegion(null, null, PlayRegion.resolve(-5, -5, 1000))
        assertRegion(null, null, PlayRegion.resolve(10, 20, 0))
    }

    @Test
    fun `positions snap to the nearest region boundary`() {
        val region = PlayRegion.resolve(250, 750, 1000)
        assertEquals(0.25f, region.clampFraction(0.1f))
        assertEquals(0.5f, region.clampFraction(0.5f))
        assertEquals(0.75f, region.clampFraction(0.9f))
        assertEquals(0f, PlayRegion.resolve(0, 0, 0).clampFraction(0.5f))
    }

    @Test
    fun `start is adjustable while end is not set and leaves end at zero`() {
        assertEquals(wave(400, 0), wave(0, 0).withStart(400, 1000))
        assertEquals(wave(999, 0), wave(0, 0).withStart(5000, 1000))
    }

    @Test
    fun `start and end stay ordered`() {
        assertEquals(wave(499, 500), wave(100, 500).withStart(800, 1000))
        assertEquals(wave(100, 101), wave(100, 500).withEnd(50, 1000))
        assertEquals(wave(100, 1000), wave(100, 500).withEnd(5000, 1000))
    }

    @Test
    fun `end can be cleared`() = assertEquals(wave(100, 0), wave(100, 500).withEnd(0, 1000))

    @Test
    fun `stored points survive when the file could not be decoded`() {
        assertEquals(wave(100, 500), wave(100, 500).withStart(0, 0))
        assertEquals(wave(100, 500), wave(100, 500).withEnd(0, 0))
    }
}
