package com.lladlam.melox.playback.karaoke

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class KaraokeAudioProcessorTest {
    private val original = KaraokeMix(preferNpu = false)
    private val solo = original.copy(enabled = true, vocals = 100, backing = 0)
    private val stereo = AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT)

    private fun pcm(frames: Int, amplitude: Short): ByteBuffer {
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        repeat(frames * 2) { input.putShort(amplitude) }
        input.flip()
        return input
    }

    private fun start(config: () -> KaraokeMix) = KaraokeAudioProcessor({ false }, config).apply {
        assertEquals(stereo, configure(stereo))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    @Test fun disabledPcmIsBitExactAndImmediate() {
        val processor = start { original }
        val input = pcm(704, -12345)
        val expected = input.duplicate()
        processor.queueInput(input)
        assertFalse(input.hasRemaining())
        assertEquals(expected, processor.output)
        processor.queueEndOfStream()
        assertTrue(processor.isEnded)
        processor.reset()
    }

    @Test fun finishPreservesPartialFramesExactlyOnce() {
        val processor = start { solo }
        processor.queueInput(pcm(701, 8192))
        val bytes = processor.output.remaining()
        processor.queueEndOfStream()
        val tail = processor.output.remaining()
        assertEquals(701 * 4, bytes + tail)
        assertEquals(0, processor.output.remaining())
        assertTrue(processor.isEnded)
        processor.reset()
    }

    @Test fun seekDiscardsOldDeckHistory() {
        val processor = start { solo }
        processor.queueInput(pcm(401, 8192))
        assertEquals(0, processor.output.remaining())
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(pcm(801, 0))
        processor.queueEndOfStream()
        assertEquals(pcm(801, 0), processor.output)
        processor.reset()
    }

    @Test fun switchingOffDrainsBufferedAudioBeforeDryPcm() {
        var config = solo
        val processor = start { config }
        processor.queueInput(pcm(257, 2000))
        assertFalse(processor.output.hasRemaining())
        config = original
        processor.queueInput(pcm(333, -1234))
        val output = processor.output
        assertEquals((257 + 333) * 4, output.remaining())
        output.position(257 * 4)
        assertEquals(pcm(333, -1234), output)
        processor.reset()
    }

    @Test fun equalGainsDoNotLeakOrDelayAudio() {
        val processor = start { solo.copy(vocals = 0, backing = 0) }
        processor.queueInput(pcm(901, Short.MAX_VALUE))
        assertEquals(pcm(901, 0), processor.output)
        processor.reset()
    }

    @Test fun unsupportedFormatsBypassWithoutReadingSamples() {
        val processor = KaraokeAudioProcessor({ false }) { solo }
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(
            AudioProcessor.AudioFormat(48000, 6, C.ENCODING_PCM_16BIT)))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(
            AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT)))
    }
}
