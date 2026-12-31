package com.lladlam.melox.playback.karaoke

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Each Media3 deck has its own STFT, asynchronous inference tickets and end-of-stream tail. */
internal class KaraokeAudioProcessor(
    private val isPrimary: () -> Boolean,
    private val readMix: () -> KaraokeMix = { Karaoke.settings.value },
) : BaseAudioProcessor() {
    private var separator: VocalSeparator? = null
    private var previous = KaraokeMix()
    private var gain = 1f
    private var firstBuffer = true

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount !in 1..2 || inputAudioFormat.sampleRate <= 0) {
            if (isPrimary()) Karaoke.report(Karaoke.settings.value, "当前音频格式无法分离，已保留原声")
            return AudioProcessor.AudioFormat.NOT_SET
        }
        // Keep the PCM stage available when the user enables separation mid-song.
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val config = readMix()
        val split = config.enabled && config.vocals != config.backing
        val channels = inputAudioFormat.channelCount
        val pending = (separator?.bufferedFrames ?: 0) * 2 * channels
        val output = replaceOutputBuffer(remaining + pending)
        val desired = if (config.enabled) config.vocals / 100f else 1f
        if (firstBuffer) {
            gain = desired
            firstBuffer = false
        }
        if (separator != null && (!split || config.preferNpu != previous.preferNpu)) {
            val finalMix = if (config.enabled) config else config.copy(vocals = 100, backing = 100)
            separator?.finish(output, finalMix)
            releaseStream()
            gain = desired
        }
        if (split) {
            val stream = separator ?: VocalSeparator(
                inputAudioFormat.sampleRate, channels, if (config.preferNpu) AcceleratorWorker() else null,
            ).also { separator = it }
            stream.process(inputBuffer, output, config)
            if (isPrimary()) Karaoke.report(config, stream.status)
        } else if (desired == 1f && gain == 1f) {
            output.put(inputBuffer)
        } else {
            val ramp = minOf(remaining / (channels * 2), inputAudioFormat.sampleRate / 100).coerceAtLeast(1)
            var i = 0
            while (inputBuffer.hasRemaining()) {
                val level = gain + (desired - gain) * minOf(++i, ramp) / ramp
                repeat(channels) {
                    val sample = (inputBuffer.short * level).roundToInt().coerceIn(-32768, 32767)
                    output.putShort(sample.toShort())
                }
            }
            gain = desired
        }
        previous = config
        output.flip()
    }

    override fun onQueueEndOfStream() {
        val stream = separator ?: return
        val output = replaceOutputBuffer(stream.bufferedFrames * inputAudioFormat.channelCount * 2)
        stream.finish(output, previous)
        output.flip()
        releaseStream()
    }

    private fun releaseStream() {
        separator?.close()
        separator = null
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        releaseStream()
        gain = 1f
        firstBuffer = true
        if (isPrimary() && isActive) Karaoke.idle()
    }

    override fun onReset() = releaseStream()
}
