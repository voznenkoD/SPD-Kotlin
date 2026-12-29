package org.xebia.spdmanager.audio

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream

/**
 * Reads a linear-PCM [AudioInputStream] into normalized per-channel floats. Handles 8/16/24/32-bit
 * signed and unsigned integer PCM in either endianness, plus 32/64-bit float PCM.
 */
internal object PcmReader {

    fun read(stream: AudioInputStream): DecodedAudio {
        val format = stream.format
        val channels = format.channels.coerceAtLeast(1)
        val bytesPerSample = ((format.sampleSizeInBits + 7) / 8).coerceAtLeast(1)
        val frameSize = if (format.frameSize > 0) format.frameSize else bytesPerSample * channels
        val bytes = stream.readAllBytes()
        val frames = bytes.size / frameSize
        if (frames <= 0) throw AudioDecodeException("Audio file contains no samples")

        val out = List(channels) { FloatArray(frames) }
        for (frame in 0 until frames) {
            val frameOffset = frame * frameSize
            for (ch in 0 until channels) {
                out[ch][frame] = sampleToFloat(
                    bytes = bytes,
                    offset = frameOffset + ch * bytesPerSample,
                    bytesPerSample = bytesPerSample,
                    bigEndian = format.isBigEndian,
                    encoding = format.encoding
                )
            }
        }

        val rate = format.sampleRate.toInt()
        if (rate <= 0) throw AudioDecodeException("Audio file has an unspecified sample rate")
        return DecodedAudio(out, rate)
    }

    private fun sampleToFloat(
        bytes: ByteArray,
        offset: Int,
        bytesPerSample: Int,
        bigEndian: Boolean,
        encoding: AudioFormat.Encoding
    ): Float {
        if (encoding == AudioFormat.Encoding.PCM_FLOAT) {
            val bits = readRaw(bytes, offset, bytesPerSample, bigEndian)
            return when (bytesPerSample) {
                4 -> Float.fromBits(bits.toInt())
                8 -> Double.fromBits(bits).toFloat()
                else -> throw AudioDecodeException("Unsupported float sample size: ${bytesPerSample * 8}-bit")
            }
        }

        val raw = readRaw(bytes, offset, bytesPerSample, bigEndian)
        val width = bytesPerSample * 8
        val fullScale = 1L shl (width - 1)
        return when (encoding) {
            AudioFormat.Encoding.PCM_UNSIGNED -> ((raw - fullScale).toFloat() / fullScale)
            // PCM_SIGNED (and anything else that reached here) is two's complement: sign-extend.
            else -> {
                val signed = if (width >= 64) raw else (raw shl (64 - width)) shr (64 - width)
                signed.toFloat() / fullScale
            }
        }.coerceIn(-1f, 1f)
    }

    /** Reads [bytesPerSample] bytes as an unsigned little- or big-endian integer. */
    private fun readRaw(bytes: ByteArray, offset: Int, bytesPerSample: Int, bigEndian: Boolean): Long {
        var value = 0L
        for (i in 0 until bytesPerSample) {
            val b = bytes[offset + i].toLong() and 0xFF
            value = if (bigEndian) (value shl 8) or b else value or (b shl (8 * i))
        }
        return value
    }
}
