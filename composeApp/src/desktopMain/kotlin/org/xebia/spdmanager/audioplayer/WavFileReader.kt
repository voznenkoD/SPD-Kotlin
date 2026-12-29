package org.xebia.spdmanager.audioplayer

import org.xebia.spdmanager.audio.AudioDecoders
import org.xebia.spdmanager.audio.DeviceAudioSpec
import java.io.File

data class WaveformData(
    val samples: List<Float>,
    val sampleRate: Int
)

/**
 * Loads a file for waveform display as a mono mix. Decoding goes through [AudioDecoders], so the
 * display works for every format the importer accepts — not just 16-bit WAV — and there is only one
 * PCM parser in the codebase.
 */
fun readWavFile(filePath: String): WaveformData {
    val file = File(filePath)
    val decoder = AudioDecoders.forFile(file) ?: return WaveformData(emptyList(), DeviceAudioSpec.SAMPLE_RATE)
    return try {
        val decoded = decoder.decode(file)
        WaveformData(decoded.toMono().asList(), decoded.sampleRate)
    } catch (e: Exception) {
        e.printStackTrace()
        WaveformData(emptyList(), DeviceAudioSpec.SAMPLE_RATE)
    }
}
