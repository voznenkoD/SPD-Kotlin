package org.xebia.spdmanager.audio

import java.io.File

sealed class AudioValidationResult {
    data object Valid : AudioValidationResult()
    data class Invalid(val message: String) : AudioValidationResult()
}

sealed class AudioPrepareResult {
    /**
     * [conversionNote] is null when the source already matched [DeviceAudioSpec] and was copied
     * verbatim; otherwise it describes what was converted, for display to the user.
     */
    data class Success(val conversionNote: String?) : AudioPrepareResult()
    data class Error(val message: String) : AudioPrepareResult()
}

/**
 * Entry point for getting an arbitrary audio file onto the device.
 *
 * Any sample rate, bit depth and channel count is accepted; [prepare] normalizes the audio to the
 * device's 44.1 kHz / 16-bit PCM WAV format. Which *containers* can be read is decided by
 * [AudioDecoders] — see [AudioDecoder] for how to add MP3/AAC/FLAC and friends.
 */
object AudioImport {

    /** Extensions accepted by the open/drop handlers, lowercase without dots. */
    fun supportedExtensions(): List<String> = AudioDecoders.supportedExtensions()

    fun isSupported(file: File): Boolean = AudioDecoders.forFile(file) != null

    /** Cheap, non-decoding checks so bad files are rejected before any wave bookkeeping happens. */
    fun validate(file: File): AudioValidationResult {
        if (!file.exists() || !file.isFile) {
            return AudioValidationResult.Invalid("File does not exist: ${file.name}")
        }
        if (file.length() <= 0L) {
            return AudioValidationResult.Invalid("File is empty: ${file.name}")
        }
        AudioDecoders.plannedFormatNameFor(file)?.let { formatName ->
            return AudioValidationResult.Invalid(
                "$formatName import is not supported yet. Convert the file to WAV or AIFF first."
            )
        }
        val decoder = AudioDecoders.forFile(file)
            ?: return AudioValidationResult.Invalid(
                "Unsupported file type '.${file.extension}'. Supported: " +
                    supportedExtensions().joinToString(", ") { ".$it" }
            )
        val info = decoder.probe(file)
        if (info != null && info.channels != null && info.channels < 1) {
            return AudioValidationResult.Invalid("Audio file has no channels: ${file.name}")
        }
        return AudioValidationResult.Valid
    }

    /**
     * Decodes [source], converts it to the device spec and writes it to [destination] as WAV.
     * [destination] is only created on success — a failed decode/convert leaves no partial file
     * behind, so the caller's wave bookkeeping stays consistent with what is on disk.
     */
    fun prepare(source: File, destination: File): AudioPrepareResult {
        when (val validation = validate(source)) {
            is AudioValidationResult.Invalid -> return AudioPrepareResult.Error(validation.message)
            AudioValidationResult.Valid -> Unit
        }
        val decoder = AudioDecoders.forFile(source)
            ?: return AudioPrepareResult.Error("No decoder available for ${source.name}")

        return try {
            val decoded = decoder.decode(source)
            val converted = AudioConverter.toDeviceSpec(decoded)
            if (converted.frameCount <= 0) {
                return AudioPrepareResult.Error("Audio file contains no samples: ${source.name}")
            }
            DeviceAudioWriter.write(converted, destination)
            AudioPrepareResult.Success(conversionNote(decoded, converted, source))
        } catch (e: AudioDecodeException) {
            runCatching { destination.delete() }
            AudioPrepareResult.Error(e.message ?: "Failed to decode ${source.name}")
        } catch (e: Exception) {
            runCatching { destination.delete() }
            AudioPrepareResult.Error("Failed to convert ${source.name}: ${e.message}")
        }
    }

    private fun conversionNote(source: DecodedAudio, converted: DecodedAudio, file: File): String? {
        val changes = buildList {
            if (source.sampleRate != converted.sampleRate) {
                add("${source.sampleRate} Hz to ${converted.sampleRate} Hz")
            }
            if (source.channelCount != converted.channelCount) {
                add("${source.channelCount} channels to ${converted.channelCount}")
            }
            val sourceBits = AudioDecoders.forFile(file)?.probe(file)?.bitsPerSample
            if (sourceBits != null && sourceBits != DeviceAudioSpec.BITS_PER_SAMPLE) {
                add("$sourceBits-bit to ${DeviceAudioSpec.BITS_PER_SAMPLE}-bit")
            }
            if (file.extension.lowercase() !in setOf("wav", "wave")) {
                add("${file.extension.uppercase()} to WAV")
            }
        }
        return if (changes.isEmpty()) null else "Converted ${changes.joinToString(", ")}"
    }
}
