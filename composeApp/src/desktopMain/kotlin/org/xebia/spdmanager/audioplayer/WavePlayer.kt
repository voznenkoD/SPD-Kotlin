package org.xebia.spdmanager.audioplayer

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.xebia.spdmanager.model.PlayRegion
import java.io.File
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

/**
 * The single owner of wave playback. One clip, one transport state, one position poller — shared by
 * every view showing the wave (the docked compact panel and the pop-out Details window observe the
 * same state instead of each running their own loop).
 *
 * Threading: clip creation/opening is the expensive part and happens on [Dispatchers.IO], so
 * pressing Play never blocks the UI thread. All clip mutations are serialised on [lock].
 *
 * The clip holds the wave from frame 0 up to the region's end, so playback stops there
 * sample-accurately on its own while clip positions remain positions within the whole wave.
 *
 * Observability is deliberately split:
 * - [transport] is Compose state — it changes rarely, so recomposing on it is fine and lets the UI
 *   swap button enablement.
 * - [anchor] is **not** Compose state. Position updates ~20x/second and must never invalidate
 *   composition; the playhead reads it from a frame callback and writes into a float state that only
 *   a `graphicsLayer` block observes.
 */
object WavePlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private var clip: Clip? = null
    private var loadedPath: String? = null
    private var pollJob: Job? = null
    private var startedAtNanos: Long = 0L

    /** Region and whole-wave duration of the loaded clip; fixed until playback is restarted. */
    private var regionStartFrame: Int = 0
    private var regionStartMicros: Long = 0L
    private var waveDurationMicros: Long = 0L

    @Volatile
    private var anchorRef: PlaybackAnchor = PlaybackAnchor.IDLE

    private val _transport = mutableStateOf(Transport.Stopped)

    /** Compose-observable transport state. */
    val transport: Transport get() = _transport.value

    /** Compose-observable path of the wave currently loaded into the clip, if any. */
    private val _loadedFile = mutableStateOf<String?>(null)
    val loadedFile: State<String?> get() = _loadedFile

    /** Plain (non-snapshot) read of the current anchor — safe to call from a frame callback. */
    fun anchor(): PlaybackAnchor = anchorRef

    /**
     * Starts [region] of [file], or resumes it if it is the paused current file — a resume keeps the
     * region playback was started with. Returns immediately; the clip is opened on an IO thread.
     */
    fun play(file: File, region: PlayRegion) {
        val path = file.absolutePath
        scope.launch {
            val resumed = synchronized(lock) {
                val existing = clip
                if (existing != null && loadedPath == path && _transport.value == Transport.Paused) {
                    existing.start()
                    startedAtNanos = System.nanoTime()
                    publish(Transport.Playing, existing.microsecondPosition)
                    true
                } else {
                    false
                }
            }
            if (resumed) {
                startPolling()
                return@launch
            }

            synchronized(lock) { releaseClip() }
            val opened = runCatching {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    AudioSystem.getAudioInputStream(file).use { stream ->
                        val upToEnd = region.end
                            ?.let { AudioInputStream(stream, stream.format, it.toLong()) }
                            ?: stream
                        AudioSystem.getClip().also { it.open(upToEnd) }
                    }
                }
            }.getOrNull() ?: return@launch

            synchronized(lock) {
                clip = opened
                loadedPath = path
                _loadedFile.value = path
                val frameRate = opened.format.frameRate.toDouble()
                regionStartFrame = region.firstFrame
                regionStartMicros = (region.firstFrame * 1_000_000.0 / frameRate).toLong()
                waveDurationMicros = (region.totalFrames * 1_000_000.0 / frameRate).toLong()
                opened.framePosition = regionStartFrame
                opened.start()
                startedAtNanos = System.nanoTime()
                publish(Transport.Playing, regionStartMicros)
            }
            startPolling()
        }
    }

    /** Freezes playback at the current position; [play] resumes from here. */
    fun pause() {
        synchronized(lock) {
            val current = clip ?: return
            if (_transport.value != Transport.Playing) return
            // Transport is published BEFORE stopping the clip so the poller cannot mistake this for
            // the clip reaching its natural end.
            publish(Transport.Paused, current.microsecondPosition)
            current.stop()
        }
        pollJob?.cancel()
    }

    /** Stops playback and rewinds to the start of the region. */
    fun stop() {
        synchronized(lock) {
            val current = clip
            publish(Transport.Stopped, regionStartMicros)
            current?.stop()
            current?.flush()
            current?.framePosition = regionStartFrame
        }
        pollJob?.cancel()
    }

    /** Stops and closes the clip, releasing its audio line. */
    fun release() {
        pollJob?.cancel()
        synchronized(lock) { releaseClip() }
    }

    /** Releases the clip if the wave on screen is no longer the one loaded. */
    fun stopIfDifferentWave(path: String?) {
        synchronized(lock) {
            if (loadedPath != null && loadedPath != path) {
                releaseClip()
            } else {
                return
            }
        }
        pollJob?.cancel()
    }

    /**
     * Jumps to [fraction] of the whole wave (0f..1f), kept inside the region being played, and
     * continues to play if it was playing. Returns the resulting position, or null when stopped.
     */
    fun seekTo(fraction: Float): Float? {
        synchronized(lock) {
            val current = clip ?: return null
            if (_transport.value == Transport.Stopped || waveDurationMicros <= 0L) return null
            val lastFrame = current.frameLength - 1
            if (lastFrame < regionStartFrame) return null
            val waveFrames = waveDurationMicros / 1_000_000.0 * current.format.frameRate
            val target = (fraction.coerceIn(0f, 1f) * waveFrames).toInt()
                .coerceIn(regionStartFrame, lastFrame)
            val wasPlaying = _transport.value == Transport.Playing
            // Stop before repositioning and flush the line, otherwise already-buffered audio keeps
            // playing from the old position and the sound lags the playhead.
            if (wasPlaying) current.stop()
            current.flush()
            current.framePosition = target
            if (wasPlaying) {
                current.start()
                startedAtNanos = System.nanoTime()
            }
            publish(_transport.value, current.microsecondPosition)
            return (target / waveFrames).toFloat()
        }
    }

    /** Must be called while holding [lock]. */
    private fun publish(transport: Transport, positionMicros: Long) {
        anchorRef = PlaybackAnchor(
            transport = transport,
            anchorMicros = positionMicros,
            anchorNanos = System.nanoTime(),
            durationMicros = waveDurationMicros,
            endMicros = clip?.microsecondLength ?: waveDurationMicros
        )
        _transport.value = transport
    }

    /** Must be called while holding [lock]. */
    private fun releaseClip() {
        clip?.let { existing ->
            runCatching {
                existing.stop()
                existing.flush()
                existing.close()
            }
        }
        clip = null
        loadedPath = null
        _loadedFile.value = null
        regionStartFrame = 0
        regionStartMicros = 0L
        waveDurationMicros = 0L
        publish(Transport.Stopped, 0L)
    }

    /**
     * Single shared poller: re-anchors the position from the clip ~20x/second and detects the clip
     * reaching its natural end. Replaces the previous 100 Hz per-screen loop.
     */
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                val ended = synchronized(lock) {
                    val current = clip ?: return@synchronized true
                    if (_transport.value != Transport.Playing) return@synchronized true
                    // A clip that is no longer running after the start-up grace period has played to
                    // its end; pause/stop publish their transport first and never reach here.
                    val settled = System.nanoTime() - startedAtNanos > START_GRACE_NANOS
                    if (!current.isRunning && settled) {
                        publish(Transport.Stopped, regionStartMicros)
                        current.stop()
                        current.flush()
                        current.framePosition = regionStartFrame
                        true
                    } else {
                        publish(Transport.Playing, current.microsecondPosition)
                        false
                    }
                }
                if (ended) break
            }
        }
    }

    private const val POLL_INTERVAL_MS = 50L
    private const val START_GRACE_NANOS = 150_000_000L
}
