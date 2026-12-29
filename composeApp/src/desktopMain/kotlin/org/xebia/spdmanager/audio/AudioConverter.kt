package org.xebia.spdmanager.audio

/**
 * Brings [DecodedAudio] in line with [DeviceAudioSpec]: folds surplus channels down to stereo and
 * resamples to 44.1 kHz. Bit depth is applied when writing (see [DeviceAudioWriter]), since the
 * intermediate representation is always float.
 */
object AudioConverter {

    fun toDeviceSpec(audio: DecodedAudio): DecodedAudio {
        val folded = foldChannels(audio)
        return resample(folded)
    }

    /**
     * The device plays mono or stereo, so 1 and 2 channels pass through untouched. Wider sources
     * are mixed down to stereo by averaging the odd/even channels, which keeps the stereo image of
     * typical multichannel material rather than collapsing it to mono.
     */
    private fun foldChannels(audio: DecodedAudio): DecodedAudio {
        if (audio.channelCount <= DeviceAudioSpec.MAX_CHANNELS) return audio

        val frames = audio.frameCount
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        var leftCount = 0
        var rightCount = 0
        audio.channels.forEachIndexed { index, channel ->
            val target = if (index % 2 == 0) left else right
            for (i in 0 until frames) target[i] += channel[i]
            if (index % 2 == 0) leftCount++ else rightCount++
        }
        for (i in 0 until frames) {
            if (leftCount > 0) left[i] /= leftCount
            if (rightCount > 0) right[i] /= rightCount
        }
        return DecodedAudio(listOf(left, right), audio.sampleRate)
    }

    private fun resample(audio: DecodedAudio): DecodedAudio {
        if (audio.sampleRate == DeviceAudioSpec.SAMPLE_RATE) return audio
        val converted = audio.channels.map {
            Resampler.resample(it, audio.sampleRate, DeviceAudioSpec.SAMPLE_RATE)
        }
        return DecodedAudio(converted, DeviceAudioSpec.SAMPLE_RATE)
    }
}
