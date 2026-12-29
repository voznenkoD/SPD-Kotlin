package org.xebia.spdmanager.audio

import java.io.File

/**
 * Turns one family of source files into [DecodedAudio]. Implementations are the only place that
 * knows about a container/codec; everything downstream (resampling, channel fold-down, writing)
 * works on [DecodedAudio] alone.
 *
 * To add a format:
 *  1. Implement this interface — typically by wrapping a decoder library in [decode], or by simply
 *     adding a `javax.sound.sampled` SPI jar to the desktop runtime classpath, which
 *     [JavaSoundDecoder] picks up automatically without any new code.
 *  2. Add it to [AudioDecoders], or register it with [AudioDecoders.register] at startup.
 *  3. Drop its extensions from [AudioDecoders.plannedExtensions] so the "not supported yet" message
 *     stops firing for them.
 */
interface AudioDecoder {
    /** Human-readable name, used in error messages. */
    val name: String

    /** Lowercase extensions without the leading dot, e.g. `setOf("wav", "aiff")`. */
    val extensions: Set<String>

    fun supports(file: File): Boolean = file.extension.lowercase() in extensions

    /** Best-effort format probe for user-facing messages; null when it cannot be determined. */
    fun probe(file: File): SourceAudioInfo?

    /** @throws AudioDecodeException if the file cannot be decoded. */
    fun decode(file: File): DecodedAudio
}

/**
 * Registry of available [AudioDecoder]s, resolved by file extension. [JavaSoundDecoder] is always
 * present and covers WAV/AIFF/AU plus anything a `javax.sound.sampled` SPI on the classpath adds;
 * [FfmpegDecoder] covers the compressed formats.
 */
object AudioDecoders {
    private val decoders = mutableListOf<AudioDecoder>(JavaSoundDecoder, FfmpegDecoder)

    /** Later registrations win, so a purpose-built decoder can override the Java Sound fallback. */
    fun register(decoder: AudioDecoder) {
        decoders.removeAll { it.name == decoder.name }
        decoders.add(decoder)
    }

    fun all(): List<AudioDecoder> = decoders.toList()

    fun forFile(file: File): AudioDecoder? = decoders.lastOrNull { it.supports(file) }

    /** Every extension that can be imported right now, lowercase and without dots, sorted. */
    fun supportedExtensions(): List<String> =
        decoders.flatMap { it.extensions }.distinct().sorted()

    /**
     * Formats we intend to support but have no decoder for yet. Kept separate from "unknown file"
     * so the user gets a precise message instead of a generic rejection.
     */
    val plannedExtensions: Map<String, String> = mapOf(
        "opus" to "Opus",
        "wma" to "Windows Media Audio"
    )

    fun notSupportedYet(formatName: String): String =
        "$formatName import is not supported yet. Convert the file to WAV or AIFF first."

    /** Non-null when [file] is a format on the roadmap that no registered decoder handles yet. */
    fun plannedFormatNameFor(file: File): String? {
        val ext = file.extension.lowercase()
        if (decoders.any { ext in it.extensions }) return null
        return plannedExtensions[ext]
    }
}
