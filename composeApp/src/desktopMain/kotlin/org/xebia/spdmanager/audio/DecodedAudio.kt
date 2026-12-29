package org.xebia.spdmanager.audio

/**
 * Target audio specification of the SPD-Pro device. Every wave written into WAVE/DATA must match
 * this, so imports of any other rate/depth are converted to it (see [AudioImport]).
 */
object DeviceAudioSpec {
    const val SAMPLE_RATE = 44100
    const val BITS_PER_SAMPLE = 16
    /** The device plays mono or stereo waves; anything wider is folded down on import. */
    const val MAX_CHANNELS = 2
}

/**
 * Fully decoded audio, de-interleaved into one [FloatArray] per channel with samples normalized to
 * -1.0..1.0. This is the single intermediate representation every decoder produces and every
 * converter/writer consumes, so adding a new source format never touches the conversion code.
 */
class DecodedAudio(
    val channels: List<FloatArray>,
    val sampleRate: Int
) {
    init {
        require(channels.isNotEmpty()) { "Decoded audio must have at least one channel" }
        require(channels.all { it.size == channels[0].size }) { "Channels must be equal length" }
        require(sampleRate > 0) { "Sample rate must be positive (got $sampleRate)" }
    }

    val channelCount: Int get() = channels.size
    val frameCount: Int get() = channels[0].size

    /** Average of all channels — used for waveform display and for mono fold-down. */
    fun toMono(): FloatArray {
        if (channelCount == 1) return channels[0]
        val out = FloatArray(frameCount)
        for (i in out.indices) {
            var sum = 0f
            for (ch in channels) sum += ch[i]
            out[i] = sum / channelCount
        }
        return out
    }
}

/** What a decoder could learn about a source file without fully decoding it. Used for messages. */
data class SourceAudioInfo(
    val encoding: String,
    val sampleRate: Int?,
    val bitsPerSample: Int?,
    val channels: Int?,
    /** Name of the format to show the user; null when the file extension already says it. */
    val formatName: String? = null
) {
    fun describe(): String = buildString {
        append(encoding)
        sampleRate?.let { append(", $it Hz") }
        bitsPerSample?.let { append(", $it-bit") }
        channels?.let { append(", ${if (it == 1) "mono" else if (it == 2) "stereo" else "$it channels"}") }
    }
}

/** Thrown by [AudioDecoder.decode] when a file cannot be turned into [DecodedAudio]. */
class AudioDecodeException(message: String, cause: Throwable? = null) : Exception(message, cause)
