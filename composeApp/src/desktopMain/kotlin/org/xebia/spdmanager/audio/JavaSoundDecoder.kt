package org.xebia.spdmanager.audio

import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.UnsupportedAudioFileException

/**
 * Decoder backed by `javax.sound.sampled`. Covers the JDK's built-in containers (WAV, AIFF, AU) at
 * any PCM width, and automatically covers any extra format contributed by an audio SPI jar on the
 * runtime classpath — adding e.g. an MP3 SPI makes `.mp3` importable with no code change here.
 */
object JavaSoundDecoder : AudioDecoder {
    override val name: String = "Java Sound"

    /** JDK built-ins, plus whatever file types the installed SPI providers advertise. */
    override val extensions: Set<String>
        get() = buildSet {
            addAll(BUILT_IN_EXTENSIONS)
            runCatching {
                AudioSystem.getAudioFileTypes().forEach { type ->
                    type.extension?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }

    private val BUILT_IN_EXTENSIONS = setOf("wav", "wave", "aif", "aiff", "aifc", "au", "snd")

    override fun probe(file: File): SourceAudioInfo? = runCatching {
        val format = AudioSystem.getAudioFileFormat(file).format
        SourceAudioInfo(
            encoding = format.encoding.toString(),
            sampleRate = format.sampleRate.toInt().takeIf { it > 0 },
            bitsPerSample = format.sampleSizeInBits.takeIf { it > 0 },
            channels = format.channels.takeIf { it > 0 }
        )
    }.getOrNull()

    override fun decode(file: File): DecodedAudio {
        val stream = try {
            AudioSystem.getAudioInputStream(file)
        } catch (e: UnsupportedAudioFileException) {
            throw AudioDecodeException("Not a recognized audio file: ${file.name}", e)
        } catch (e: Exception) {
            throw AudioDecodeException("Failed to open ${file.name}: ${e.message}", e)
        }

        return stream.use { opened ->
            // Compressed/companded encodings (ULAW, ALAW, MPEG via SPI, ...) are handed to Java
            // Sound for conversion into linear PCM first; linear PCM is read directly so we keep
            // full control over bit depth and endianness.
            val linear = if (opened.format.encoding.isLinearPcm()) opened else toLinearPcm(opened, file)
            linear.use { PcmReader.read(it) }
        }
    }

    private fun AudioFormat.Encoding.isLinearPcm(): Boolean =
        this == AudioFormat.Encoding.PCM_SIGNED ||
            this == AudioFormat.Encoding.PCM_UNSIGNED ||
            this == AudioFormat.Encoding.PCM_FLOAT

    private fun toLinearPcm(stream: AudioInputStream, file: File): AudioInputStream {
        val source = stream.format
        // Keep the source sample rate and channel count here: resampling and channel fold-down are
        // done by our own code so behaviour does not depend on which converters are installed.
        val sampleRate = if (source.sampleRate > 0) source.sampleRate else DeviceAudioSpec.SAMPLE_RATE.toFloat()
        val channels = if (source.channels > 0) source.channels else 2
        val target = AudioFormat(
            AudioFormat.Encoding.PCM_SIGNED,
            sampleRate,
            16,
            channels,
            channels * 2,
            sampleRate,
            false
        )
        if (!AudioSystem.isConversionSupported(target, source)) {
            throw AudioDecodeException(
                "No decoder installed for ${source.encoding} audio (${file.name})"
            )
        }
        return AudioSystem.getAudioInputStream(target, stream)
    }
}
