package org.xebia.spdmanager.audio

import org.bytedeco.ffmpeg.ffmpeg
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Encodes fixtures with the bundled FFmpeg and imports them back through the real pipeline. */
class CompressedImportTest {
    private val dir: File = Files.createTempDirectory("spd-compressed").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private val rate = DeviceAudioSpec.SAMPLE_RATE

    private fun ffmpeg(vararg args: String) {
        val command = listOf(FfmpegDecoder.program(ffmpeg::class.java), "-nostdin", "-v", "error", "-y") + args
        val result = FfmpegDecoder.run(command, 30)
        assertEquals(0, result.exitCode, result.output)
    }

    /** A stereo half-second tone burst starting at [onset] with silence around it. */
    private fun sourceWav(onset: Int = 0, frames: Int = rate): File {
        val tone = FloatArray(frames) { i ->
            if (i in onset until onset + rate / 2) (sin(2 * PI * 1000 * (i - onset) / rate) * 0.5).toFloat() else 0f
        }
        return File(dir, "source.wav").also {
            DeviceAudioWriter.write(DecodedAudio(listOf(tone, FloatArray(frames) { i -> -tone[i] }), rate), it)
        }
    }

    private fun encode(name: String, vararg options: String, source: File = sourceWav()): File =
        File(dir, name).also { ffmpeg("-i", source.path, *options, it.path) }

    private fun import(source: File): Pair<DecodedAudio, String?> {
        val destination = File(dir, "imported.wav")
        val result = AudioImport.prepare(source, destination)
        assertIs<AudioPrepareResult.Success>(result, "${source.name}: $result")
        return JavaSoundDecoder.decode(destination) to result.conversionNote
    }

    private fun importError(source: File): String {
        val destination = File(dir, "imported.wav")
        val result = AudioImport.prepare(source, destination)
        assertIs<AudioPrepareResult.Error>(result, "${source.name} should be refused")
        assertFalse(destination.exists(), "nothing may be left behind")
        return result.message
    }

    @Test
    fun `every format imports with its codec named`() {
        val cases = listOf(
            encode("a.mp3", "-c:a", "libmp3lame") to "MP3 to WAV",
            encode("b.aac", "-c:a", "aac") to "AAC to WAV",
            encode("c.m4a", "-c:a", "aac") to "AAC to WAV",
            encode("d.m4a", "-c:a", "alac") to "ALAC to WAV",
            encode("e.mp4", "-c:a", "aac") to "AAC to WAV",
            encode("f.flac", "-c:a", "flac") to "FLAC to WAV",
            encode("g.ogg", "-c:a", "vorbis", "-strict", "-2") to "Ogg Vorbis to WAV",
            encode("h.oga", "-c:a", "vorbis", "-strict", "-2") to "Ogg Vorbis to WAV",
            encode("i.aiff", "-c:a", "pcm_s16be") to "AIFF to WAV"
        )
        for ((file, note) in cases) {
            assertTrue(AudioImport.isSupported(file), file.name)
            val (audio, actualNote) = import(file)
            assertEquals("Converted $note", actualNote, file.name)
            assertEquals(2, audio.channelCount, file.name)
            assertTrue(abs(audio.frameCount - rate) < 3000, "${file.name}: ${audio.frameCount} frames")
            val peak = audio.channels[0].copyOfRange(5000, 15000).maxOf { abs(it) }
            assertTrue(peak in 0.4f..0.6f, "${file.name}: peak $peak")
        }
    }

    @Test
    fun `16-bit lossless files are bit-exact`() {
        val random = Random(1)
        val noise = List(2) { FloatArray(20_001) { random.nextInt(-32768, 32768) / 32768f } }
        val source = File(dir, "noise.wav")
        DeviceAudioWriter.write(DecodedAudio(noise, rate), source)
        // AIFC "sowt" is little-endian PCM, which Java Sound cannot read.
        val files = listOf(
            encode("n.flac", source = source),
            encode("n.m4a", "-c:a", "alac", source = source),
            encode("n.aiff", "-c:a", "pcm_s16be", source = source),
            encode("n.aifc", "-c:a", "pcm_s16le", "-f", "aiff", source = source)
        )
        for (file in files) {
            val (audio, _) = import(file)
            for (ch in 0..1) assertContentEquals(noise[ch], audio.channels[ch], "${file.name} channel $ch")
        }
    }

    @Test
    fun `declared encoder padding is trimmed so hits stay on time`() {
        val onset = 10_000
        val source = sourceWav(onset)
        for (file in listOf(encode("p.mp3", "-c:a", "libmp3lame", "-b:a", "320k", source = source),
            encode("p.m4a", "-c:a", "aac", "-b:a", "256k", source = source))) {
            val (audio, _) = import(file)
            // Untrimmed encoder delay would be 1000+ frames.
            val firstLoud = audio.channels[0].indexOfFirst { abs(it) > 0.1f }
            assertTrue(abs(firstLoud - onset) < 40, "${file.name}: hit at $firstLoud, expected $onset")
            assertEquals(rate, audio.frameCount, "${file.name}: length")
        }
    }

    @Test
    fun `Apple gapless tags are applied`() {
        // Values as written by macOS afconvert for one second of audio.
        fun range(timeBase: String, startPts: String, durationTs: String, tag: String, frames: Int) =
            FfmpegDecoder.declaredAudioRange(
                mapOf(
                    "codec_name" to "aac", "format_name" to "mov,mp4,m4a", "time_base" to timeBase,
                    "start_pts" to startPts, "duration_ts" to durationTs, "TAG:iTunSMPB" to tag
                ), frames, 44100
            )
        assertEquals(
            0 until 44100,
            range("1/44100", "2112", "47104", " 00000000 00000840 0000037C 000000000000AC44 00000000", 44992)
        )
        assertEquals(
            // The untrimmed half of the delay plus the 962-frame decoder delay.
            3074 until 3074 + 44100,
            range("1/22050", "1056", "25600", " 00000000 00000840 0000059E 0000000000005622 00000000", 49088)
        )
        // Nonsense must not cut audio.
        assertEquals(0 until 44992, range("1/44100", "0", "10", " 00000000 zz", 44992))
    }

    @Test
    fun `other rates depths and channel counts are converted`() {
        val (flac, note) = import(encode("hi.flac", "-ar", "96000", "-sample_fmt", "s32"))
        assertTrue(abs(flac.frameCount - rate) <= 2)
        assertNotNull(note)
        assertTrue("96000 Hz to 44100 Hz" in note && "24-bit to 16-bit" in note, note)

        val (mono, _) = import(encode("mono.mp3", "-ac", "1", "-ar", "22050"))
        assertEquals(1, mono.channelCount)
        assertTrue(abs(mono.frameCount - rate) <= 4, "${mono.frameCount}")

        val (surround, _) = import(encode("six.flac", "-ac", "6"))
        assertEquals(2, surround.channelCount)
    }

    @Test
    fun `tags cover art and video are ignored`() {
        val cover = File(dir, "cover.png")
        ffmpeg("-f", "lavfi", "-i", "color=red:s=64x64", "-frames:v", "1", cover.path)
        val source = sourceWav()
        for (name in listOf("art.mp3", "art.flac", "art.m4a")) {
            val file = File(dir, name)
            ffmpeg(
                "-i", source.path, "-i", cover.path, "-map", "1:v", "-map", "0:a", "-c:v", "copy",
                "-disposition:v", "attached_pic", "-metadata", "title=Кік", file.path
            )
            assertEquals(2, import(file).first.channelCount)
        }
        val video = File(dir, "video.mp4")
        ffmpeg("-f", "lavfi", "-i", "testsrc=s=64x64:d=1", "-i", source.path, "-c:v", "mpeg4", "-c:a", "aac", video.path)
        assertEquals(2, import(video).first.channelCount)
    }

    @Test
    fun `awkward file names work`() {
        val file = encode("plain.mp3")
        for (name in listOf("Кік & снейр 100%.mp3", "-i file:x 'q'.mp3")) {
            import(file.copyTo(File(dir, name)))
        }
    }

    @Test
    fun `opus is refused by name`() {
        val ogg = encode("o.ogg", "-c:a", "libopus")
        val message = importError(ogg)
        assertTrue("Opus" in message && "not supported yet" in message, message)
        val byExtension = importError(ogg.copyTo(File(dir, "o.opus")))
        assertTrue("Opus" in byExtension && "not supported yet" in byExtension, byExtension)
    }

    @Test
    fun `unusable files are refused`() {
        for (extension in FfmpegDecoder.extensions) {
            val junk = File(dir, "junk.$extension").apply { writeBytes(Random(2).nextBytes(20_000)) }
            assertTrue(importError(junk).contains(junk.name))
        }
        val silentVideo = File(dir, "noaudio.mp4")
        ffmpeg("-f", "lavfi", "-i", "testsrc=s=64x64:d=1", "-c:v", "mpeg4", silentVideo.path)
        assertTrue("contains no audio" in importError(silentVideo))

        val flac = encode("whole.flac")
        val damaged = File(dir, "damaged.flac").apply {
            writeBytes(flac.readBytes().also { bytes -> for (i in bytes.size / 2 until bytes.size / 2 + 200) bytes[i] = 0x55 })
        }
        assertTrue("damaged" in importError(damaged))

        // Same length tag, so the MP4 structure stays valid.
        val m4a = encode("clear.m4a", "-c:a", "aac").readBytes()
        val at = String(m4a, Charsets.ISO_8859_1).indexOf("mp4a")
        "drms".forEachIndexed { i, c -> m4a[at + i] = c.code.toByte() }
        assertTrue("DRM" in importError(File(dir, "locked.m4a").apply { writeBytes(m4a) }))
    }

    @Test
    fun `a playlist posing as audio cannot pull in other files`() {
        val other = encode("other.mp3")
        val playlist = File(dir, "list.mp3").apply {
            writeText("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n${other.path}\n#EXT-X-ENDLIST\n")
        }
        importError(playlist)
    }
}
