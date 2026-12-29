package org.xebia.spdmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.xebia.spdmanager.ui.theme.*
import org.xebia.spdmanager.ui.theme.Typography as AppTypography
import org.xebia.spdmanager.audioplayer.Transport
import org.xebia.spdmanager.audioplayer.WavePlayer
import org.xebia.spdmanager.audioplayer.readWavFile
import org.xebia.spdmanager.model.Device
import org.xebia.spdmanager.model.Wave
import org.xebia.spdmanager.model.playRegion
import org.xebia.spdmanager.model.withEnd
import org.xebia.spdmanager.model.withStart
import org.xebia.spdmanager.ui.components.wave.WaveParamKnobs
import org.xebia.spdmanager.ui.waveform.DisplayWaveformWithGrid
import org.xebia.spdmanager.ui.waveform.WaveMarker
import java.io.File
import kotlin.math.roundToInt

/** Waveform height (dp, before the grid-label strip) per view mode. */
private const val WAVE_HEIGHT_COMPACT = 56
private const val WAVE_HEIGHT_FULL = 140

/**
 * Wave details view, rendered in two modes:
 * - [compact] = true (docked bottom panel on the main screen): short waveform at fixed zoom,
 *   no zoom controls, and a "Details" button that opens the full view via [onShowDetails].
 * - [compact] = false (pop-out window): tall waveform with +/- zoom controls.
 */
@Composable
fun WaveDetailsScreen(
    wave: Wave?,
    device: Device?,
    onWaveChange: (Wave) -> Unit = {},
    compact: Boolean = false,
    onShowDetails: () -> Unit = {}
) {
    val path by remember { mutableStateOf(device?.rootPath) }
    // Key only on the audio file (wave.path), not the whole Wave: editing tempo/beat/measure/start/end
    // produces a new Wave copy but the same underlying file, so the WAV must NOT be re-decoded per edit.
    val filePath = remember(wave?.path, path) {
        if (wave != null && !path.isNullOrEmpty()) "$path/WAVE/DATA/${wave.path}" else ""
    }

    val waveformData = remember(filePath) {
        if (filePath.isNotEmpty()) readWavFile(filePath) else null
    }

    if (wave == null || waveformData == null) {
        Box(modifier = Modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) {
            Text("No wave selected", style = AppTypography.body, color = ColorTextSecondary)
        }
        return
    }

    val totalSamples = waveformData.samples.size
    val region = wave.playRegion(totalSamples)

    var zoomLevel by remember { mutableStateOf(1.25f) }

    // Transport is Compose state and changes rarely, so observing it here is cheap.
    val transport = WavePlayer.transport

    // The playhead position lives in a float state that ONLY the waveform's graphicsLayer block
    // reads. Writing it every frame therefore invalidates that layer alone — this screen, its knobs
    // and its buttons are never recomposed by playback.
    val playhead = remember { mutableFloatStateOf(0f) }

    // Selecting a different wave must not leave the previous one playing under a new waveform.
    LaunchedEffect(filePath) {
        WavePlayer.stopIfDifferentWave(filePath)
    }

    // Frame-paced driver: one update per displayed frame, interpolated from the shared anchor that
    // the player re-syncs from the clip ~20x/second. withFrameNanos only paces the loop; the time
    // base is System.nanoTime(), matching the anchor.
    LaunchedEffect(transport, filePath) {
        if (transport == Transport.Playing) {
            while (true) {
                withFrameNanos { }
                playhead.floatValue = WavePlayer.anchor().fractionAt(System.nanoTime())
            }
        } else if (transport == Transport.Paused) {
            playhead.floatValue = WavePlayer.anchor().fractionAt(System.nanoTime())
        }
    }

    // While stopped the playhead rests where the next Play will begin, following Start edits.
    // Playing/paused audio keeps the region it was started with.
    LaunchedEffect(transport, filePath, region) {
        if (transport == Transport.Stopped) playhead.floatValue = region.startFraction ?: 0f
    }

    val outerPadding = if (compact) Spacing.l else Spacing.xl
    val sectionGap = if (compact) Spacing.m else Spacing.l

    Column(modifier = Modifier.fillMaxWidth().padding(outerPadding)) {
        // Waveform with playhead — zoom is fixed in compact mode (resizing lives in the pop-out).
        Row(modifier = Modifier.fillMaxWidth()) {
            DisplayWaveformWithGrid(
                waveformData = waveformData,
                // Passed as a lambda, not a value: the read must happen in the layer phase.
                positionFraction = { playhead.floatValue },
                zoomLevel = if (compact) 1f else zoomLevel,
                height = if (compact) WAVE_HEIGHT_COMPACT else WAVE_HEIGHT_FULL,
                startFraction = region.startFraction,
                endFraction = region.endFraction,
                onMarkerDrag = { marker, fraction ->
                    val frame = (fraction * totalSamples).roundToInt()
                    onWaveChange(
                        when (marker) {
                            WaveMarker.Start -> wave.withStart(frame, totalSamples)
                            // At least 1: 0 would unset End and make it jump to the end of the wave.
                            WaveMarker.End -> wave.withEnd(frame.coerceAtLeast(1), totalSamples)
                        }
                    )
                },
                onSeek = { fraction ->
                    // Move the playhead immediately so scrubbing tracks the pointer without waiting
                    // for the next poll. The player clamps to the region it is playing, which may
                    // differ from the edited one.
                    playhead.floatValue = WavePlayer.seekTo(fraction) ?: region.clampFraction(fraction)
                }
            )
        }

        Spacer(Modifier.height(sectionGap))

        // Read-only identity below the waveform — compact, left-aligned
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xxl),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReadOnlyParam("Number", wave.number.toString())
            ReadOnlyParam("Name", wave.name)
            ReadOnlyParam("Path", wave.path, modifier = Modifier.weight(1f, fill = false))
        }

        Spacer(Modifier.height(sectionGap))

        // Lower area split into left (editable knobs) and right (playback controls) zones,
        // separated by a vertical grey divider line.
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WaveParamKnobs(
                wave = wave,
                totalSamples = totalSamples,
                onWaveChange = onWaveChange,
                modifier = Modifier.weight(1f)
            )

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(ColorDivider)
            )

            Column(
                modifier = Modifier.padding(start = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.m)
            ) {
                if (compact) {
                    Button(
                        onClick = onShowDetails,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ColorAccentOrange,
                            contentColor = ColorTextOnAccent
                        ),
                        shape = ShapeDefault,
                        modifier = Modifier.height(Heights.button)
                    ) { Text("Details") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        Button(
                            onClick = { zoomLevel *= 1.25f },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ColorAccentOrange,
                                contentColor = ColorTextOnAccent
                            ),
                            shape = ShapeDefault,
                            modifier = Modifier.height(Heights.button)
                        ) { Text("+") }
                        Button(
                            onClick = { zoomLevel /= 1.25f },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ColorAccentOrange,
                                contentColor = ColorTextOnAccent
                            ),
                            shape = ShapeDefault,
                            modifier = Modifier.height(Heights.button)
                        ) { Text("-") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    TransportButton(
                        label = "Play",
                        enabled = transport != Transport.Playing,
                        onClick = { WavePlayer.play(File(filePath), region) }
                    )
                    TransportButton(
                        label = "Pause",
                        enabled = transport == Transport.Playing,
                        onClick = { WavePlayer.pause() }
                    )
                    TransportButton(
                        label = "Stop",
                        enabled = transport != Transport.Stopped,
                        onClick = { WavePlayer.stop() }
                    )
                }
            }
        }
    }
}

/**
 * Transport control styled per the app design system; disabled state uses the surface/disabled-text
 * pair rather than a dimmed accent so it reads as unavailable.
 */
@Composable
private fun TransportButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = ColorAccentOrange,
            contentColor = ColorTextOnAccent,
            disabledContainerColor = ColorSurface,
            disabledContentColor = ColorTextDisabled
        ),
        shape = ShapeDefault,
        contentPadding = PaddingValues(horizontal = Spacing.l),
        modifier = Modifier.height(Heights.button)
    ) { Text(label, style = AppTypography.label) }
}

@Composable
private fun ReadOnlyParam(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = "$label:", style = AppTypography.caption, color = ColorTextSecondary)
        Text(
            text = value,
            style = AppTypography.body,
            color = ColorTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
