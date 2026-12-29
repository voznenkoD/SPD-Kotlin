package org.xebia.spdmanager.ui.waveform

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import org.xebia.spdmanager.audioplayer.WaveformData
import org.xebia.spdmanager.model.Wave
import org.xebia.spdmanager.ui.components.wave.WaveParamKnobs
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Enforces the core performance contract: advancing the playhead must not recompose the waveform,
 * the parameter knobs, or their call site. If `positionFraction` is ever changed back from a lambda
 * to a plain value parameter, the call site has to read the position state during composition and
 * these tests fail.
 *
 * The counter must live in the SAME composition scope as the call it measures — a wrapper taking a
 * `content: @Composable () -> Unit` would put the content in its own scope and never observe its
 * recompositions. `changing zoom does recompose the waveform` is the control that proves the
 * counters are actually sensitive.
 */
@OptIn(ExperimentalTestApi::class)
class PlayheadRecompositionTest {

    private fun waveform(frames: Int = 20_000) = WaveformData(
        samples = List(frames) { (sin(2 * PI * 440 * it / 44100) * 0.8).toFloat() },
        sampleRate = 44100
    )

    private val wave = Wave(
        number = 1,
        name = "TestWave",
        path = "00/TestWave.wav",
        tagRef = 0,
        tempo = 1200,
        beat = 4,
        measure = 1,
        start = 0,
        end = 20_000
    )

    @Composable
    private fun CountedWaveform(
        counter: AtomicInteger,
        data: WaveformData,
        position: FloatState,
        zoomLevel: Float
    ) {
        counter.incrementAndGet()
        DisplayWaveformWithGrid(
            waveformData = data,
            positionFraction = { position.floatValue },
            zoomLevel = zoomLevel,
            height = 140
        )
    }

    @Composable
    private fun CountedKnobs(counter: AtomicInteger, wave: Wave, totalSamples: Int) {
        counter.incrementAndGet()
        WaveParamKnobs(wave = wave, totalSamples = totalSamples, onWaveChange = {})
    }

    @Test
    fun `advancing the playhead does not recompose the waveform or knobs`() = runComposeUiTest {
        val position = mutableFloatStateOf(0f)
        val waveformCompositions = AtomicInteger(0)
        val knobCompositions = AtomicInteger(0)
        val data = waveform()

        setContent {
            Column {
                CountedWaveform(waveformCompositions, data, position, zoomLevel = 1.25f)
                CountedKnobs(knobCompositions, wave, totalSamples = 20_000)
            }
        }
        waitForIdle()

        val waveformBaseline = waveformCompositions.get()
        val knobBaseline = knobCompositions.get()
        assertTrue(waveformBaseline > 0, "waveform should have composed at least once")
        assertTrue(knobBaseline > 0, "knobs should have composed at least once")

        // Simulate a second of playback at 60 fps.
        repeat(60) { frame ->
            position.floatValue = frame / 60f
            waitForIdle()
        }

        assertEquals(
            waveformBaseline,
            waveformCompositions.get(),
            "playhead movement recomposed the waveform"
        )
        assertEquals(
            knobBaseline,
            knobCompositions.get(),
            "playhead movement recomposed the parameter knobs"
        )
    }

    @Test
    fun `changing zoom does recompose the waveform`() = runComposeUiTest {
        // Control: proves the counter is sensitive, so the assertions above cannot pass merely
        // because the renderer never reacts to anything. Zoom legitimately rebuilds the static layer.
        val position = mutableFloatStateOf(0f)
        val zoom = mutableFloatStateOf(1f)
        val compositions = AtomicInteger(0)
        val data = waveform()

        setContent {
            CountedWaveform(compositions, data, position, zoomLevel = zoom.floatValue)
        }
        waitForIdle()
        val baseline = compositions.get()

        zoom.floatValue = 2f
        waitForIdle()

        assertTrue(
            compositions.get() > baseline,
            "zoom change should rebuild the static layer (was $baseline, now ${compositions.get()})"
        )
    }

    @Test
    fun `playhead position is read during the layer phase, not composition`() = runComposeUiTest {
        // The lambda must actually be consumed — a renderer that ignores it would satisfy the
        // no-recomposition assertions trivially.
        val position = mutableFloatStateOf(0f)
        val reads = AtomicInteger(0)
        val data = waveform()

        setContent {
            DisplayWaveformWithGrid(
                waveformData = data,
                positionFraction = { reads.incrementAndGet(); position.floatValue },
                zoomLevel = 1f,
                height = 140
            )
        }
        waitForIdle()

        val baseline = reads.get()
        assertTrue(baseline > 0, "position lambda was never invoked")

        position.floatValue = 0.5f
        waitForIdle()

        assertTrue(
            reads.get() > baseline,
            "position change must re-invoke the lambda via the graphics layer (was $baseline, now ${reads.get()})"
        )
    }
}
