package org.xebia.spdmanager.audioplayer

/** Transport state of the single shared wave player. */
enum class Transport { Stopped, Playing, Paused }

/**
 * Immutable snapshot of playback position, from which the playhead position at any later instant can
 * be derived without touching the audio clip.
 *
 * The clip is polled only ~20x/second; every display frame in between extrapolates from
 * [anchorMicros] using elapsed wall-clock time. Each poll installs a fresh anchor, so extrapolation
 * error cannot accumulate — it is bounded by one poll interval of clock drift.
 *
 * [anchorNanos] and the `nowNanos` passed to [fractionAt] must come from the **same** clock
 * (`System.nanoTime()`). Frame callbacks are used only to pace updates, never as a time base, since
 * `withFrameNanos` makes no guarantee about sharing `System.nanoTime()`'s epoch.
 */
data class PlaybackAnchor(
    val transport: Transport,
    val anchorMicros: Long,
    val anchorNanos: Long,
    val durationMicros: Long,
    /** Where playback stops; extrapolation never runs past it. */
    val endMicros: Long = durationMicros
) {
    /** Playhead position in 0f..1f at [nowNanos]; frozen unless [transport] is [Transport.Playing]. */
    fun fractionAt(nowNanos: Long): Float {
        if (durationMicros <= 0L) return 0f
        val micros = when (transport) {
            Transport.Playing ->
                (anchorMicros + (nowNanos - anchorNanos) / 1_000L).coerceAtMost(endMicros)
            Transport.Paused, Transport.Stopped -> anchorMicros
        }
        return (micros.toDouble() / durationMicros).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        val IDLE = PlaybackAnchor(Transport.Stopped, 0L, 0L, 0L)
    }
}
