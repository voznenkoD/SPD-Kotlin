package org.xebia.spdmanager.audio

import java.io.ByteArrayInputStream
import java.io.File
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.roundToInt

/** Writes [DecodedAudio] as a device-compatible WAV: 44.1 kHz, 16-bit signed PCM, little-endian. */
object DeviceAudioWriter {

    fun write(audio: DecodedAudio, destination: File) {
        require(audio.sampleRate == DeviceAudioSpec.SAMPLE_RATE) {
            "Audio must be resampled to ${DeviceAudioSpec.SAMPLE_RATE} Hz before writing"
        }
        require(audio.channelCount in 1..DeviceAudioSpec.MAX_CHANNELS) {
            "Audio must be mono or stereo before writing (got ${audio.channelCount} channels)"
        }

        val frames = audio.frameCount
        val channels = audio.channelCount
        val bytes = ByteArray(frames * channels * 2)
        var offset = 0
        for (frame in 0 until frames) {
            for (ch in 0 until channels) {
                // Scale by 32768 (not 32767) so a 16-bit source decoded with the same full-scale
                // divisor round-trips bit-exactly; clamp so +1.0 lands on the top code instead of
                // wrapping to negative.
                val value = (audio.channels[ch][frame] * 32768f).roundToInt().coerceIn(-32768, 32767)
                bytes[offset++] = (value and 0xFF).toByte()
                bytes[offset++] = ((value shr 8) and 0xFF).toByte()
            }
        }

        val format = AudioFormat(
            AudioFormat.Encoding.PCM_SIGNED,
            DeviceAudioSpec.SAMPLE_RATE.toFloat(),
            DeviceAudioSpec.BITS_PER_SAMPLE,
            channels,
            channels * 2,
            DeviceAudioSpec.SAMPLE_RATE.toFloat(),
            false
        )
        AudioInputStream(ByteArrayInputStream(bytes), format, frames.toLong()).use { stream ->
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, destination)
        }
    }
}
