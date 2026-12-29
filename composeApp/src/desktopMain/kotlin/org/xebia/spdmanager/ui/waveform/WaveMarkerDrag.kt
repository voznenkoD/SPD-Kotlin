package org.xebia.spdmanager.ui.waveform

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.awt.Cursor
import kotlin.math.abs

enum class WaveMarker { Start, End }

private val GRAB_TOLERANCE = 8.dp

/**
 * The marker grabbed by a press at [x], or null if none is within [tolerance]. The nearest wins; on a
 * tie the side pressed decides, so coinciding markers can always be pulled apart.
 */
internal fun markerAt(x: Float, startX: Float, endX: Float, tolerance: Float): WaveMarker? {
    val toStart = abs(x - startX)
    val toEnd = abs(x - endX)
    return when {
        minOf(toStart, toEnd) > tolerance -> null
        toStart == toEnd -> if (x <= startX) WaveMarker.Start else WaveMarker.End
        toStart < toEnd -> WaveMarker.Start
        else -> WaveMarker.End
    }
}

/**
 * Drags the Start/End markers. A marker that is not set (null fraction) is grabbed at its edge of the
 * wave. Must be the innermost pointer modifier: it consumes presses on a marker before the seek
 * gestures see them, and leaves all others alone.
 */
@Composable
internal fun Modifier.waveMarkerDrag(
    startFraction: Float?,
    endFraction: Float?,
    widthPx: Float,
    onMarkerDrag: (WaveMarker, Float) -> Unit
): Modifier {
    // Read through state instead of keying pointerInput on them: each drag step changes them, and a
    // changed key would cancel the drag in progress.
    val startX by rememberUpdatedState((startFraction ?: 0f) * widthPx)
    val endX by rememberUpdatedState((endFraction ?: 1f) * widthPx)
    val currentOnDrag by rememberUpdatedState(onMarkerDrag)
    var hovering by remember { mutableStateOf(false) }

    return this
        .pointerHoverIcon(
            if (hovering) PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)) else PointerIcon.Default
        )
        .pointerInput(widthPx) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    // Keep the cursor while a button is held, i.e. during a marker drag or a seek.
                    if (event.changes.any { it.pressed }) continue
                    val x = event.changes.first().position.x
                    hovering = event.type != PointerEventType.Exit &&
                        markerAt(x, startX, endX, GRAB_TOLERANCE.toPx()) != null
                }
            }
        }
        .pointerInput(widthPx) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val marker = markerAt(down.position.x, startX, endX, GRAB_TOLERANCE.toPx())
                    ?: return@awaitEachGesture
                down.consume()
                // Keep the grab offset so the marker does not jump to the pointer.
                val offset = (if (marker == WaveMarker.Start) startX else endX) - down.position.x
                horizontalDrag(down.id) { change ->
                    change.consume()
                    currentOnDrag(marker, ((change.position.x + offset) / widthPx).coerceIn(0f, 1f))
                }
            }
        }
}
