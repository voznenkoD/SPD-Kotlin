package org.xebia.spdmanager.model

/**
 * The part of a wave that is played, in sample frames. [start] and [end] are null when "not set"
 * (stored as 0) or invalid; that side then falls back to the file's own boundary.
 */
data class PlayRegion(val start: Int?, val end: Int?, val totalFrames: Int) {
    val firstFrame: Int get() = start ?: 0

    /** Exclusive. */
    val endFrame: Int get() = end ?: totalFrames

    val startFraction: Float? get() = start?.let(::fractionOf)
    val endFraction: Float? get() = end?.let(::fractionOf)

    /** Keeps a 0f..1f wave position inside the region. */
    fun clampFraction(fraction: Float): Float =
        fraction.coerceIn(fractionOf(firstFrame), fractionOf(endFrame))

    private fun fractionOf(frame: Int): Float =
        if (totalFrames <= 0) 0f else (frame.toDouble() / totalFrames).toFloat()

    companion object {
        /** An End beyond the file is ignored; a Start at or after the resulting end is ignored. */
        fun resolve(start: Int, end: Int, totalFrames: Int): PlayRegion {
            val total = totalFrames.coerceAtLeast(0)
            val validEnd = end.takeIf { it in 1..total }
            val validStart = start.takeIf { it in 1 until (validEnd ?: total) }
            return PlayRegion(validStart, validEnd, total)
        }
    }
}

fun Wave.playRegion(totalFrames: Int): PlayRegion = PlayRegion.resolve(start, end, totalFrames)

/** Highest Start that still leaves a non-empty region; an unset End does not limit it. */
fun Wave.maxStart(totalFrames: Int): Int =
    (playRegion(totalFrames).endFrame - 1).coerceAtLeast(0)

/** Sets Start, keeping it before End. End is never changed, so an unset End stays 0. */
fun Wave.withStart(requested: Int, totalFrames: Int): Wave =
    if (totalFrames <= 0) this else copy(start = requested.coerceIn(0, maxStart(totalFrames)))

/** Sets End, keeping it after Start; 0 clears it. */
fun Wave.withEnd(requested: Int, totalFrames: Int): Wave = when {
    totalFrames <= 0 -> this
    requested <= 0 -> copy(end = 0)
    else -> copy(end = requested.coerceIn(playRegion(totalFrames).firstFrame + 1, totalFrames))
}
