package org.xebia.spdmanager.audioplayer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackAnchorTest {

    private val oneSecond = 1_000_000L

    @Test
    fun `playing extrapolates position from elapsed time`() {
        val anchor = PlaybackAnchor(Transport.Playing, 0L, 0L, oneSecond)

        // Half a second of wall clock into a one-second wave.
        assertEquals(0.5f, anchor.fractionAt(500_000_000L), 0.001f)
        assertEquals(0.25f, anchor.fractionAt(250_000_000L), 0.001f)
    }

    @Test
    fun `paused position is frozen regardless of elapsed time`() {
        val anchor = PlaybackAnchor(Transport.Paused, 400_000L, 0L, oneSecond)

        assertEquals(0.4f, anchor.fractionAt(0L), 0.001f)
        assertEquals(0.4f, anchor.fractionAt(5_000_000_000L), 0.001f)
    }

    @Test
    fun `stopped reports its anchor position and does not advance`() {
        val anchor = PlaybackAnchor(Transport.Stopped, 0L, 0L, oneSecond)

        assertEquals(0f, anchor.fractionAt(900_000_000L), 0.001f)
    }

    @Test
    fun `position is clamped to the wave bounds`() {
        val anchor = PlaybackAnchor(Transport.Playing, 0L, 0L, oneSecond)

        assertEquals(1f, anchor.fractionAt(5_000_000_000L), 0.001f, "must not run past the end")
        assertEquals(0f, anchor.fractionAt(-5_000_000_000L), 0.001f, "must not run before the start")
    }

    @Test
    fun `zero duration is safe`() {
        val anchor = PlaybackAnchor(Transport.Playing, 0L, 0L, 0L)
        assertEquals(0f, anchor.fractionAt(1_000_000_000L))
        assertEquals(0f, PlaybackAnchor.IDLE.fractionAt(1_000_000_000L))
    }

    @Test
    fun `re-anchoring resyncs so extrapolation error cannot accumulate`() {
        // The interpolator has drifted ahead: it would report 0.60 at this instant...
        val drifted = PlaybackAnchor(Transport.Playing, 500_000L, 0L, oneSecond)
        val now = 100_000_000L
        assertEquals(0.6f, drifted.fractionAt(now), 0.001f)

        // ...but a poll reports the clip is actually at 0.55. The new anchor governs from here,
        // so the error is bounded by one poll interval instead of compounding.
        val resynced = PlaybackAnchor(Transport.Playing, 550_000L, now, oneSecond)
        assertEquals(0.55f, resynced.fractionAt(now), 0.001f)
        assertEquals(0.60f, resynced.fractionAt(now + 50_000_000L), 0.001f)
    }

    @Test
    fun `position advances monotonically while playing`() {
        val anchor = PlaybackAnchor(Transport.Playing, 0L, 0L, oneSecond)
        var previous = -1f
        for (frame in 0..60) {
            val value = anchor.fractionAt(frame * 16_666_666L)
            assertTrue(value >= previous, "frame $frame went backwards: $value < $previous")
            previous = value
        }
    }

    @Test
    fun `playing does not extrapolate past the region end`() {
        val anchor = PlaybackAnchor(Transport.Playing, 200_000L, 0L, oneSecond, endMicros = 600_000L)
        assertEquals(0.5f, anchor.fractionAt(300_000_000L), 0.001f)
        assertEquals(0.6f, anchor.fractionAt(900_000_000L), 0.001f)
    }
}
