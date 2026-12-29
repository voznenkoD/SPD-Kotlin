package org.xebia.spdmanager.audio

import java.io.ByteArrayInputStream
import java.io.File
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioImportTest {

    private fun tempFile(suffix: String): File =
        File.createTempFile("spd-audio-test", suffix).also { it.deleteOnExit() }

    /** Writes a sine sweep as a WAV with the given format, to act as an arbitrary source file. */
    private fun writeSourceWav(
        file: File,
        sampleRate: Int,
        bits: Int,
        channels: Int,
        frames: Int,
        signed: Boolean = true,
        bigEndian: Boolean = false,
        frequency: Double = 440.0
    ) {
        val bytesPerSample = bits / 8
        val bytes = ByteArray(frames * channels * bytesPerSample)
        var offset = 0
        val fullScale = (1L shl (bits - 1)).toDouble()
        for (frame in 0 until frames) {
            val value = sin(2 * PI * frequency * frame / sampleRate) * 0.5
            for (ch in 0 until channels) {
                var raw = (value * (fullScale - 1)).toLong()
                if (!signed) raw += fullScale.toLong()
                for (i in 0 until bytesPerSample) {
                    val shift = if (bigEndian) 8 * (bytesPerSample - 1 - i) else 8 * i
                    bytes[offset + i] = ((raw shr shift) and 0xFF).toByte()
                }
                offset += bytesPerSample
            }
        }
        val format = AudioFormat(
            if (signed) AudioFormat.Encoding.PCM_SIGNED else AudioFormat.Encoding.PCM_UNSIGNED,
            sampleRate.toFloat(),
            bits,
            channels,
            channels * bytesPerSample,
            sampleRate.toFloat(),
            bigEndian
        )
        AudioInputStream(ByteArrayInputStream(bytes), format, frames.toLong()).use {
            AudioSystem.write(it, AudioFileFormat.Type.WAVE, file)
        }
    }

    private fun assertDeviceSpec(file: File, expectedChannels: Int) {
        val format = AudioSystem.getAudioFileFormat(file).format
        assertEquals(DeviceAudioSpec.SAMPLE_RATE, format.sampleRate.toInt(), "sample rate")
        assertEquals(DeviceAudioSpec.BITS_PER_SAMPLE, format.sampleSizeInBits, "bit depth")
        assertEquals(expectedChannels, format.channels, "channels")
        assertEquals(AudioFormat.Encoding.PCM_SIGNED, format.encoding, "encoding")
    }

    @Test
    fun `converts 48kHz 24-bit stereo to 44_1kHz 16-bit`() {
        val source = tempFile(".wav")
        writeSourceWav(source, sampleRate = 48000, bits = 24, channels = 2, frames = 48000)
        val dest = tempFile(".wav")

        val result = AudioImport.prepare(source, dest)

        assertTrue(result is AudioPrepareResult.Success, "prepare failed: $result")
        assertNotNull(result.conversionNote)
        assertDeviceSpec(dest, expectedChannels = 2)
        // One second in at 48 kHz must stay one second at 44.1 kHz (within a frame of rounding).
        val frames = AudioSystem.getAudioFileFormat(dest).frameLength
        assertTrue(abs(frames - 44100) <= 2, "expected ~44100 frames, got $frames")
    }

    @Test
    fun `converts 8-bit unsigned 22kHz mono`() {
        val source = tempFile(".wav")
        writeSourceWav(source, sampleRate = 22050, bits = 8, channels = 1, frames = 2205, signed = false)
        val dest = tempFile(".wav")

        val result = AudioImport.prepare(source, dest)

        assertTrue(result is AudioPrepareResult.Success, "prepare failed: $result")
        assertDeviceSpec(dest, expectedChannels = 1)
        val frames = AudioSystem.getAudioFileFormat(dest).frameLength
        assertTrue(abs(frames - 4410) <= 2, "expected ~4410 frames, got $frames")
    }

    @Test
    fun `converts big-endian 32-bit source`() {
        val source = tempFile(".wav")
        writeSourceWav(
            source, sampleRate = 96000, bits = 32, channels = 2, frames = 9600, bigEndian = true
        )
        val dest = tempFile(".wav")

        val result = AudioImport.prepare(source, dest)

        assertTrue(result is AudioPrepareResult.Success, "prepare failed: $result")
        assertDeviceSpec(dest, expectedChannels = 2)
    }

    @Test
    fun `already conforming file imports without a conversion note`() {
        val source = tempFile(".wav")
        writeSourceWav(source, sampleRate = 44100, bits = 16, channels = 2, frames = 4410)
        val dest = tempFile(".wav")

        val result = AudioImport.prepare(source, dest)

        assertTrue(result is AudioPrepareResult.Success, "prepare failed: $result")
        assertNull(result.conversionNote, "no conversion should be reported")
        assertDeviceSpec(dest, expectedChannels = 2)
    }

    @Test
    fun `conversion preserves signal level`() {
        val source = tempFile(".wav")
        writeSourceWav(source, sampleRate = 48000, bits = 16, channels = 1, frames = 48000, frequency = 220.0)
        val dest = tempFile(".wav")

        assertTrue(AudioImport.prepare(source, dest) is AudioPrepareResult.Success)

        val decoded = JavaSoundDecoder.decode(dest).toMono()
        // Skip the filter's edge ramp at both ends before measuring the peak.
        val body = decoded.copyOfRange(2000, decoded.size - 2000)
        val peak = body.maxOf { abs(it) }
        assertTrue(peak in 0.45f..0.55f, "expected peak near 0.5 after conversion, got $peak")
    }

    @Test
    fun `conforming 16-bit source round-trips bit-exactly`() {
        val source = tempFile(".wav")
        writeSourceWav(source, sampleRate = 44100, bits = 16, channels = 2, frames = 4410)
        val dest = tempFile(".wav")

        assertTrue(AudioImport.prepare(source, dest) is AudioPrepareResult.Success)

        val before = JavaSoundDecoder.decode(source)
        val after = JavaSoundDecoder.decode(dest)
        assertEquals(before.channelCount, after.channelCount)
        assertEquals(before.frameCount, after.frameCount)
        for (ch in 0 until before.channelCount) {
            for (i in 0 until before.frameCount) {
                assertEquals(before.channels[ch][i], after.channels[ch][i], 0f, "channel $ch frame $i")
            }
        }
    }

    @Test
    fun `full-scale samples are clipped, not wrapped`() {
        val audio = DecodedAudio(listOf(floatArrayOf(1f, -1f, 1.5f, -1.5f)), DeviceAudioSpec.SAMPLE_RATE)
        val dest = tempFile(".wav")

        DeviceAudioWriter.write(audio, dest)

        val decoded = JavaSoundDecoder.decode(dest).channels[0]
        assertTrue(decoded.all { it >= -1f && it <= 1f }, "samples out of range: ${decoded.toList()}")
        assertTrue(decoded[0] > 0.99f, "positive full scale flipped sign: ${decoded[0]}")
        assertTrue(decoded[2] > 0.99f, "over-range positive flipped sign: ${decoded[2]}")
        assertTrue(decoded[3] < -0.99f, "over-range negative flipped sign: ${decoded[3]}")
    }

    @Test
    fun `planned formats are rejected with a specific message`() {
        val mp3 = tempFile(".mp3")
        mp3.writeBytes(ByteArray(64) { 1 })

        // Only meaningful while no MP3 decoder/SPI is installed; once one is, it must decode instead.
        if (AudioDecoders.forFile(mp3) == null) {
            val result = AudioImport.validate(mp3)
            assertTrue(result is AudioValidationResult.Invalid)
            assertTrue(result.message.contains("MP3"), "message should name the format: ${result.message}")
            assertTrue(result.message.contains("not supported yet"), result.message)
        }
    }

    @Test
    fun `unknown extensions are rejected`() {
        val odd = tempFile(".xyz")
        odd.writeBytes(ByteArray(64) { 1 })

        val result = AudioImport.validate(odd)

        assertTrue(result is AudioValidationResult.Invalid)
        assertTrue(result.message.contains("Unsupported file type"), result.message)
    }

    @Test
    fun `wav is always among the supported extensions`() {
        assertTrue(AudioImport.supportedExtensions().contains("wav"))
    }

    @Test
    fun `failed conversion leaves no partial file`() {
        val bogus = tempFile(".wav")
        bogus.writeBytes(ByteArray(512) { 0x7F })
        val dest = tempFile(".wav")
        dest.delete()

        val result = AudioImport.prepare(bogus, dest)

        assertTrue(result is AudioPrepareResult.Error, "expected failure for a non-WAV payload")
        assertTrue(!dest.exists() || dest.length() == 0L, "destination must not be left behind")
    }
}
