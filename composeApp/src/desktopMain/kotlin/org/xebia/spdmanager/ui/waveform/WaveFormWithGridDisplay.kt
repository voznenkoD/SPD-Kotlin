package org.xebia.spdmanager.ui.waveform

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine
import org.xebia.spdmanager.audioplayer.WaveformData
import org.xebia.spdmanager.ui.theme.ColorMarkerBlue
import org.xebia.spdmanager.ui.theme.ColorTextPrimary
import kotlin.math.roundToInt

private const val LABEL_STRIP_HEIGHT = 40
private const val GRID_COLUMNS = 10

/**
 * Waveform with time grid and a playhead.
 *
 * The expensive content (grid, labels, waveform outline) is drawn in a [Canvas] that does not read
 * the playhead position at all, so it is rendered once per wave/zoom/size and never again while
 * playing. The playhead is a separate 2dp element positioned by a `graphicsLayer` block that reads
 * [positionFraction] — a **lambda**, not a value, so the read happens in the layer phase and
 * advancing the playhead invalidates neither composition nor the static layer.
 *
 * [onSeek] receives a 0f..1f position when the user taps or drags across the waveform.
 *
 * [startFraction] and [endFraction] place the blue Start/End markers; null draws none. With
 * [onMarkerDrag] they can be dragged (see [waveMarkerDrag]); a press on a marker never seeks.
 */
@Composable
fun DisplayWaveformWithGrid(
    waveformData: WaveformData,
    positionFraction: () -> Float,
    zoomLevel: Float = 1f,
    height: Int = 120,
    baseWidth: Int = 800,
    startFraction: Float? = null,
    endFraction: Float? = null,
    onMarkerDrag: ((WaveMarker, Float) -> Unit)? = null,
    onSeek: ((Float) -> Unit)? = null
) {
    val samples = waveformData.samples
    val sampleRate = waveformData.sampleRate
    val durationMs = remember(samples.size, sampleRate) {
        (samples.size.toDouble() / sampleRate * 1000).toInt()
    }

    val displayWidth = (baseWidth * zoomLevel).toInt().coerceAtLeast(1)
    val totalHeight = height + LABEL_STRIP_HEIGHT
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val widthPx = remember(displayWidth, density) { with(density) { displayWidth.dp.toPx() } }
    val heightPx = remember(totalHeight, density) { with(density) { totalHeight.dp.toPx() } }

    // Geometry and text are built once per (wave, zoom, size) and reused across every frame.
    val waveformPath = remember(samples, widthPx, heightPx) {
        buildWaveformPath(samples, widthPx, heightPx)
    }
    val gridLabels = remember(durationMs, widthPx) {
        val font = Font(null, 11f)
        List(GRID_COLUMNS) { i ->
            val ms = ((i.toFloat() / GRID_COLUMNS) * durationMs).roundToInt()
            TextLine.make("${ms}ms", font)
        }
    }
    val labelPaint = remember { Paint().apply { color = 0xFF1A1A1A.toInt() } }

    Box(
        modifier = Modifier
            .horizontalScroll(scrollState)
            .height(totalHeight.dp)
            .width(displayWidth.dp)
            .background(Color(0xFFEFEFEF))
    ) {
        val seekModifier = if (onSeek == null) Modifier else Modifier
            .pointerInput(onSeek, widthPx) {
                detectTapGestures { offset -> onSeek(offset.x / widthPx) }
            }
            .pointerInput(onSeek, widthPx) {
                detectHorizontalDragGestures { change, _ ->
                    onSeek(change.position.x / widthPx)
                }
            }

        val markerModifier = if (onMarkerDrag == null) Modifier
        else Modifier.waveMarkerDrag(startFraction, endFraction, widthPx, onMarkerDrag)

        // Static layer: never reads the playhead position, so it is not redrawn while playing.
        Canvas(modifier = Modifier.fillMaxSize().then(seekModifier).then(markerModifier)) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val gridSpacing = canvasWidth / GRID_COLUMNS

            for (i in 0..GRID_COLUMNS) {
                val x = i * gridSpacing
                drawLine(
                    color = ColorTextPrimary,
                    start = Offset(x, 0f),
                    end = Offset(x, canvasHeight),
                    strokeWidth = 1f
                )
            }
            for (i in 0..4) {
                val y = i * canvasHeight / 4
                drawLine(
                    color = Color(0xFFCCCCCC),
                    start = Offset(0f, y),
                    end = Offset(canvasWidth, y),
                    strokeWidth = 0.5f
                )
            }

            drawPath(path = waveformPath, color = ColorTextPrimary, style = Stroke(width = 1f))

            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                gridLabels.forEachIndexed { i, line ->
                    native.drawTextLine(line, i * gridSpacing + 4f, canvasHeight - 5f, labelPaint)
                }
            }
        }

        // Markers get their own layer so turning a Start/End knob does not redraw the waveform.
        Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
            startFraction?.let { drawMarker(it, pointsRight = true) }
            endFraction?.let { drawMarker(it, pointsRight = false) }
        }

        // Playhead: position is read inside the graphicsLayer block, so only this layer is
        // invalidated when it advances — no recomposition, no redraw of the waveform.
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = positionFraction().coerceIn(0f, 1f) * widthPx
                }
                .background(Color.Red)
        )
    }
}

/** Full-height line with a caret at the top pointing into the region, so Start and End differ. */
private fun DrawScope.drawMarker(fraction: Float, pointsRight: Boolean) {
    val stroke = 3.dp.toPx()
    val caret = 8.dp.toPx()
    // Inset by half the stroke so a marker on the very edge of the wave is not clipped.
    val x = (fraction * size.width).coerceIn(stroke / 2, size.width - stroke / 2)
    drawLine(ColorMarkerBlue, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
    drawPath(
        path = Path().apply {
            moveTo(x, 0f)
            lineTo(if (pointsRight) x + caret else x - caret, caret / 2)
            lineTo(x, caret)
            close()
        },
        color = ColorMarkerBlue
    )
}
