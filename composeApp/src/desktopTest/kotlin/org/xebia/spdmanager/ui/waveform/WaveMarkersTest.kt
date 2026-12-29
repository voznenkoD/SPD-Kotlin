package org.xebia.spdmanager.ui.waveform

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import org.xebia.spdmanager.audioplayer.WaveformData
import org.xebia.spdmanager.ui.theme.ColorMarkerBlue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class WaveMarkersTest {
    @Test
    fun `markers are drawn at their fraction follow edits and disappear when unset`() = runComposeUiTest {
        val start = mutableStateOf<Float?>(0.25f)
        val end = mutableStateOf<Float?>(0.75f)
        val data = WaveformData(List(1000) { 0f }, 44100)
        setContent {
            DisplayWaveformWithGrid(
                waveformData = data,
                positionFraction = { 0f },
                baseWidth = 400,
                startFraction = start.value,
                endFraction = end.value
            )
        }

        fun isBlue(fraction: Float): Boolean {
            waitForIdle()
            val pixels = onRoot().captureToImage().toPixelMap()
            // Sampled below the carets and off the centre line; 400 is the wave's width in px.
            return pixels[(fraction * 400).toInt(), 30] == ColorMarkerBlue
        }
        assertEquals(listOf(true, false, true), listOf(0.25f, 0.5f, 0.75f).map(::isBlue))

        start.value = 0.5f
        end.value = null
        assertEquals(listOf(false, true, false), listOf(0.25f, 0.5f, 0.75f).map(::isBlue))
    }

    /** Drags from [fromX] to [toX] on a 400px wave; returns final start, end and whether it seeked. */
    private fun drag(
        start: Float?,
        end: Float?,
        fromX: Float,
        toX: Float,
        batched: Boolean = false
    ): Triple<Float?, Float?, Boolean> {
        val startState = mutableStateOf(start)
        val endState = mutableStateOf(end)
        var seeked = false
        runComposeUiTest {
            val data = WaveformData(List(1000) { 0f }, 44100)
            setContent {
                DisplayWaveformWithGrid(
                    waveformData = data,
                    positionFraction = { 0f },
                    baseWidth = 400,
                    startFraction = startState.value,
                    endFraction = endState.value,
                    onMarkerDrag = { marker, fraction ->
                        if (marker == WaveMarker.Start) startState.value = fraction else endState.value = fraction
                    },
                    onSeek = { seeked = true }
                )
            }
            fun x(step: Int) = fromX + (toX - fromX) * step / 4
            if (batched) {
                // The test clock never reports idle while the seek gestures hold a pressed button, so
                // a seek has to be sent as one uninterrupted gesture.
                onRoot().performMouseInput {
                    moveTo(Offset(fromX, 30f))
                    press()
                    for (step in 1..4) moveTo(Offset(x(step), 30f))
                    release()
                }
                waitForIdle()
                return@runComposeUiTest
            }
            // Separate steps with recomposition in between: the drag must survive its own edits.
            onRoot().performMouseInput { moveTo(Offset(fromX, 30f)); press() }
            for (step in 1..4) {
                onRoot().performMouseInput { moveTo(Offset(x(step), 30f)) }
                waitForIdle()
            }
            onRoot().performMouseInput { release() }
            waitForIdle()
        }
        return Triple(startState.value, endState.value, seeked)
    }

    @Test
    fun `dragging a marker moves only that marker and does not seek`() {
        // Grabbed 4px off centre: the offset is kept rather than snapping to the pointer.
        assertEquals(Triple(0.5f, 0.75f, false), drag(0.25f, 0.75f, fromX = 104f, toX = 204f))
        assertEquals(Triple(0.25f, 0.5f, false), drag(0.25f, 0.75f, fromX = 300f, toX = 200f))
    }

    @Test
    fun `dragging away from the markers seeks`() {
        assertEquals(Triple(0.25f, 0.75f, true), drag(0.25f, 0.75f, fromX = 200f, toX = 240f, batched = true))
    }

    @Test
    fun `unset markers can be pulled in from the edges`() {
        val (start, unsetEnd, seekedLeft) = drag(null, null, fromX = 2f, toX = 102f)
        assertEquals(0.25f, start)
        assertNull(unsetEnd)
        val (unsetStart, end, seekedRight) = drag(null, null, fromX = 398f, toX = 298f)
        assertNull(unsetStart)
        assertEquals(0.75f, end)
        assertTrue(!seekedLeft && !seekedRight)
    }

    @Test
    fun `coinciding markers are separated by the side pressed`() {
        assertEquals(WaveMarker.Start, markerAt(97f, 100f, 100f, 8f))
        assertEquals(WaveMarker.End, markerAt(103f, 100f, 100f, 8f))
        assertNull(markerAt(120f, 100f, 100f, 8f))
    }
}
