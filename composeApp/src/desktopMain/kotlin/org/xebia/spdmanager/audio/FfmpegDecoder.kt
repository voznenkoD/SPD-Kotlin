package org.xebia.spdmanager.audio

import org.bytedeco.javacpp.Loader
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong
import org.bytedeco.ffmpeg.ffmpeg as FfmpegProgram
import org.bytedeco.ffmpeg.ffprobe as FfprobeProgram

/**
 * Decoder for compressed formats, backed by the `ffmpeg`/`ffprobe` programs bundled with Bytedeco's
 * FFmpeg (LGPL build). They run as separate processes, so a malformed file cannot take the app down.
 *
 * Encoder delay/padding a file declares is removed, so decoded audio starts and ends where the
 * original did. FFmpeg does this itself except for parts of AAC in MP4, see [declaredAudioRange].
 */
object FfmpegDecoder : AudioDecoder {
    override val name: String = "FFmpeg"

    override val extensions: Set<String> = setOf("mp3", "aac", "m4a", "mp4", "flac", "ogg", "oga")

    /** AIFF variants stay with [JavaSoundDecoder]; only those it cannot read (AIFF-C) come here. */
    private val aiffExtensions = setOf("aif", "aiff", "aifc")

    /** Container formats FFmpeg may detect. Keeps playlists and other indirect inputs out. */
    private const val INPUT_FORMATS = "mp3,aac,mov,flac,ogg,aiff"

    private val losslessCodecs = setOf("flac", "alac")

    override fun supports(file: File): Boolean =
        super.supports(file) ||
            (file.extension.lowercase() in aiffExtensions && JavaSoundDecoder.probe(file) == null)

    override fun probe(file: File): SourceAudioInfo? = runCatching {
        val stream = readStream(file) ?: return null
        SourceAudioInfo(
            encoding = stream.codec,
            sampleRate = stream.fields["sample_rate"]?.toIntOrNull()?.takeIf { it > 0 },
            // Only lossless sources have a meaningful bit depth.
            bitsPerSample = stream.fields["bits_per_raw_sample"]?.toIntOrNull()
                ?.takeIf { it > 0 && stream.codec in losslessCodecs },
            channels = stream.fields["channels"]?.toIntOrNull()?.takeIf { it > 0 },
            formatName = formatName(stream.codec)
        )
    }.getOrNull()

    override fun decode(file: File): DecodedAudio {
        val stream = readStream(file)
            ?: throw AudioDecodeException("${file.name} contains no audio")
        if (stream.isEncrypted) {
            throw AudioDecodeException("${file.name} is DRM-protected and cannot be imported")
        }
        if (stream.codec == "opus") throw AudioDecodeException(AudioDecoders.notSupportedYet("Opus"))

        val decoded = File.createTempFile("spd-import", ".wav")
        try {
            val command = buildList {
                add(program(FfmpegProgram::class.java))
                addAll(listOf("-nostdin", "-v", "error", "-y"))
                // A decode error in a lossless file means missing audio; lossy decoders routinely
                // recover from a bad frame, so they are allowed to.
                if (stream.codec in losslessCodecs) addAll(listOf("-xerror", "-err_detect", "crccheck+explode"))
                addAll(inputOptions)
                addAll(listOf("-i", inputUrl(file), "-map", "0:a:0", "-map_metadata", "-1"))
                // Float keeps every 16/24-bit sample exact and lossy peaks unclipped.
                addAll(listOf("-c:a", "pcm_f32le", "-f", "wav", decoded.absolutePath))
            }
            if (run(command, DECODE_TIMEOUT_SECONDS).exitCode != 0) throw unreadable(file)
            // A WAV without samples is what a file with a valid header but no decodable audio yields.
            val audio = try {
                JavaSoundDecoder.decode(decoded)
            } catch (e: AudioDecodeException) {
                throw AudioDecodeException("No audio could be decoded from ${file.name}", e)
            }
            val range = declaredAudioRange(stream.fields, audio.frameCount, audio.sampleRate)
            if (range.first == 0 && range.last == audio.frameCount - 1) return audio
            return DecodedAudio(audio.channels.map { it.sliceArray(range) }, audio.sampleRate)
        } finally {
            decoded.delete()
        }
    }

    /**
     * The part of [frames] decoded frames that is real audio, for AAC in MP4. FFmpeg leaves the end
     * padding in, and skips too little at the start of Apple HE-AAC files: their `iTunSMPB` tag
     * (delay, padding, length) counts in time-base units, which are half the output rate there,
     * and leaves out the decoder's own SBR delay.
     */
    internal fun declaredAudioRange(fields: Map<String, String>, frames: Int, sampleRate: Int): IntRange {
        val all = 0 until frames
        if (fields["codec_name"] != "aac" || fields["format_name"]?.startsWith("mov") != true) return all
        val timeBase = fields["time_base"]?.split("/")?.mapNotNull { it.toDoubleOrNull() }
            ?.takeIf { it.size == 2 && it[1] > 0 } ?: return all
        fun toFrames(units: Long) = (units * timeBase[0] / timeBase[1] * sampleRate).roundToLong()

        val gapless = fields["TAG:iTunSMPB"]?.trim()?.split(" ")?.map { it.toLongOrNull(16) }
        val delay = gapless?.getOrNull(1)
        val gaplessLength = gapless?.getOrNull(3)?.takeIf { it > 0 }
        val length = gaplessLength ?: fields["duration_ts"]?.toLongOrNull() ?: return all
        // start_pts is the delay FFmpeg has already skipped.
        val skippedUnits = fields["start_pts"]?.toLongOrNull() ?: 0L
        val missedDelay = if (gaplessLength != null && delay != null) {
            val isHeAac = toFrames(1) == 2L
            toFrames(delay - skippedUnits) + if (isHeAac) SBR_DELAY_FRAMES else 0L
        } else 0L

        // Padding is at most a few codec frames; anything larger means the metadata is wrong.
        val first = missedDelay.takeIf { it in 0..MAX_PADDING_FRAMES } ?: 0L
        val excess = frames - first - toFrames(length)
        val end = if (excess in 1..MAX_PADDING_FRAMES) frames - excess else frames.toLong()
        return if (first < end) first.toInt() until end.toInt() else all
    }

    private class AudioStream(val fields: Map<String, String>) {
        val codec: String = fields["codec_name"].orEmpty()
        val isEncrypted: Boolean get() = fields["codec_tag_string"] in setOf("drms", "enca")
    }

    /** The first audio stream, or null if the file has none. */
    private fun readStream(file: File): AudioStream? {
        val command = buildList {
            add(program(FfprobeProgram::class.java))
            addAll(listOf("-v", "error"))
            addAll(inputOptions)
            addAll(listOf("-select_streams", "a:0", "-show_entries"))
            add(
                "stream=codec_name,codec_tag_string,sample_rate,channels,bits_per_raw_sample," +
                    "time_base,start_pts,duration_ts:format=format_name:format_tags=iTunSMPB"
            )
            addAll(listOf("-of", "default=noprint_wrappers=1", inputUrl(file)))
        }
        val result = run(command, PROBE_TIMEOUT_SECONDS)
        if (result.exitCode != 0) throw unreadable(file)
        val fields = result.output.lines().mapNotNull { line ->
            line.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
        }.toMap()
        return if ("codec_name" in fields || "codec_tag_string" in fields) AudioStream(fields) else null
    }

    private val inputOptions = listOf("-protocol_whitelist", "file", "-format_whitelist", INPUT_FORMATS)

    /** The explicit protocol keeps FFmpeg from interpreting anything in the path as one. */
    private fun inputUrl(file: File): String = "file:${file.absolutePath}"

    private fun unreadable(file: File) =
        AudioDecodeException("${file.name} is damaged or not a supported audio file")

    private fun formatName(codec: String): String = when (codec) {
        "vorbis" -> "Ogg Vorbis"
        "opus" -> "Opus"
        else -> if (codec.startsWith("pcm_")) "AIFF" else codec.uppercase()
    }

    /** Path of a bundled program; unpacked to the user's cache folder on first use. */
    internal fun program(type: Class<*>): String = try {
        Loader.load(type)
    } catch (e: Throwable) {
        // UnsatisfiedLinkError and friends: no native build for this platform.
        throw AudioDecodeException("The audio converter is not available on this computer", e)
    }

    internal class ProcessResult(val exitCode: Int, val output: String)

    internal fun run(command: List<String>, timeoutSeconds: Long): ProcessResult {
        // Output goes to a file so that a full pipe can never block the process or the timeout.
        val log = File.createTempFile("spd-ffmpeg", ".log")
        try {
            val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start()
            try {
                if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                    throw AudioDecodeException("Converting the audio file took too long")
                }
            } finally {
                process.destroyForcibly()
            }
            return ProcessResult(process.exitValue(), log.readText())
        } finally {
            log.delete()
        }
    }

    /** Delay of the HE-AAC (SBR) decoding stage: 481 samples at the half-rate core. */
    private const val SBR_DELAY_FRAMES = 962L
    private const val MAX_PADDING_FRAMES = 8192L
    private const val PROBE_TIMEOUT_SECONDS = 30L
    private const val DECODE_TIMEOUT_SECONDS = 300L
}
