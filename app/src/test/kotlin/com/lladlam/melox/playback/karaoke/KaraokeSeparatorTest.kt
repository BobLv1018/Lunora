package com.lladlam.melox.playback.karaoke

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class KaraokeSeparatorTest {
    private val solo = KaraokeMix(enabled = true, vocals = 100, backing = 0)
    private val instrumental = solo.copy(vocals = 0, backing = 100)

    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.nativeOrder())

    // Stationary test oscillators. No recordings, playback or access to library data.
    private fun signal(length: Int, channels: Int = 2, center: Boolean = true): ShortArray {
        return ShortArray(length * channels) { index ->
            val time = (index / channels) / 44100.0
            val mid = if (center) sin(2 * PI * 440 * time) * 7200 else 0.0
            val side = if (channels == 2) sin(2 * PI * 1200 * time) * 3150 else 0.0
            (mid + if (index % 2 == 0) side else -side).toInt().toShort()
        }
    }

    private fun process(samples: ShortArray, mix: KaraokeMix, channels: Int = 2, rate: Int = 44100,
                        chunk: Int = 337, worker: MaskWorker? = null): ShortArray {
        val stream = VocalSeparator(rate, channels, worker)
        val input = buffer(samples.size * 2)
        samples.forEach { input.putShort(it) }
        input.flip()
        val output = buffer(samples.size * 2)
        while (input.position() < input.capacity()) {
            input.limit(minOf(input.position() + chunk * channels * 2, input.capacity()))
            stream.process(input, output, mix)
            assertEquals(input.position(), output.position() + stream.bufferedFrames * channels * 2)
        }
        stream.finish(output, mix)
        assertEquals(0, stream.bufferedFrames)
        assertEquals(input.capacity(), output.position())
        stream.close()
        output.flip()
        return ShortArray(samples.size) { output.short }
    }

    @Test fun gainNormalizationAndDefaultBypass() {
        assertFalse(KaraokeMix().enabled)
        assertTrue(KaraokeMix().preferNpu)
        assertEquals(solo.copy(vocals = 150), solo.copy(vocals = 999, backing = -10).normalized())
        assertEquals(161, vocalWeights.size)
    }

    @Test fun noPaddingOrLossAtTrackBoundaries() {
        for (rate in listOf(22050, 44100, 48000, 96000, 192000)) {
            for (length in listOf(0, 1, 511, 512, 513, 1024, 4197)) {
                val samples = signal(length, 1)
                assertArrayEquals(samples, process(samples, solo.copy(backing = 100), 1, rate, 257))
            }
        }
    }

    @Test fun voiceAndResidualAreComplementaryAndPreserveStereo() {
        val samples = signal(18791)
        val voices = process(samples, solo)
        val residual = process(samples, instrumental)
        assertTrue(voices.any { abs(it.toInt()) > 1000 })
        for (i in samples.indices) {
            assertTrue(abs(samples[i] - voices[i] - residual[i]) <= 1)
            if (i % 2 == 0) assertEquals(voices[i], voices[i + 1])
        }
    }

    @Test fun stereoDifferenceStaysOutOfVoice() {
        val samples = signal(9317, center = false)
        assertArrayEquals(ShortArray(samples.size), process(samples, solo))
        assertArrayEquals(samples, process(samples, instrumental))
    }

    @Test fun intermediateGainUsesBothStems() {
        val samples = signal(11563)
        val mix = process(samples, solo.copy(vocals = 34, backing = 100))
        val voices = process(samples, solo)
        assertTrue(mix.indices.all { abs(mix[it] - (samples[it] - .66 * voices[it])) <= 1.0 })
    }

    @Test fun outputDoesNotDependOnDecoderChunkSize() {
        val samples = signal(17141)
        assertArrayEquals(process(samples, solo, chunk = 7), process(samples, solo, chunk = 4096))
    }

    @Test fun silenceAndStereoClippingAreBounded() {
        val quiet = ShortArray(8000)
        assertArrayEquals(quiet, process(quiet, solo))
        val loud = ShortArray(12000) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        assertArrayEquals(loud, process(loud, solo.copy(backing = 150)))
    }

    @Test fun staleOrMissingHardwareMasksRecomputeTheSameFrame() {
        val samples = signal(12653)
        val stale = object : MaskWorker {
            override val status = "test"
            override fun offer(ticket: MaskTicket, sequence: Long, features: FloatArray) {
                ticket.output.fill(1f)
                ticket.ready = sequence - 1
            }
            override fun close() = Unit
        }
        assertArrayEquals(process(samples, solo), process(samples, solo, worker = stale))
    }

    @Test fun acceleratorPathActuallyUsesReturnedMasksAndDrains() {
        val samples = signal(10137)
        var released = false
        val zero = object : MaskWorker {
            override val status = "test"
            override fun offer(ticket: MaskTicket, sequence: Long, features: FloatArray) {
                assertTrue(features.all { it in 0f..1f })
                ticket.output.fill(0f)
                ticket.ready = sequence
            }
            override fun close() { released = true }
        }
        assertArrayEquals(ShortArray(samples.size), process(samples, solo, worker = zero))
        assertTrue(released)
    }

    @Test fun unityMaskRestoresCenterToneWithoutWindowPulses() {
        val samples = signal(13009, 1)
        val full = object : MaskWorker {
            override val status = "test"
            override fun offer(ticket: MaskTicket, sequence: Long, features: FloatArray) {
                ticket.output.fill(1f)
                ticket.ready = sequence
            }
            override fun close() = Unit
        }
        val result = process(samples, solo, 1, worker = full)
        // DC and Nyquist are intentionally omitted. Skip the two padded windows.
        for (i in 512 until samples.size - 512) assertTrue(abs(result[i] - samples[i]) < 24)
    }
}
