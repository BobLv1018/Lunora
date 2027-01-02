package com.lladlam.melox.lan

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioRelayPcmTest {
    private fun mono(frames: Int, sample: (Int) -> Int): ByteArray =
        ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(frames) { putShort(sample(it).toShort()) }
        }.array()

    private fun packet(pcm: AudioRelayPcm): ByteArray =
        ByteArray(960) { 0x55 }.also(pcm::render)

    private fun assertMonoPacket(pcm: AudioRelayPcm, expected: (Int) -> Int) {
        val bytes = ByteBuffer.wrap(packet(pcm)).order(ByteOrder.LITTLE_ENDIAN)
        repeat(240) { i ->
            val sample = expected(i)
            assertEquals("left frame $i", sample, bytes.short.toInt())
            assertEquals("right frame $i", sample, bytes.short.toInt())
        }
    }

    @Test fun mono48kDuplicatesSignedSamplesAndStereoIsBitExact() {
        val pcm = AudioRelayPcm()
        val values = intArrayOf(Short.MIN_VALUE.toInt(), -257, 0, 256, Short.MAX_VALUE.toInt())
        pcm.offer(mono(960) { values[it % values.size] }, 48_000, 1)
        repeat(4) { assertMonoPacket(pcm) { values[it % values.size] } }

        val stereo = mono(1920) { if (it % 2 == 0) it else -it }
        pcm.offer(stereo, 48_000, 2)
        repeat(4) { i ->
            assertArrayEquals(stereo.copyOfRange(i * 960, (i + 1) * 960), packet(pcm))
        }
    }

    @Test fun mono44100InterpolatesAcrossDecoderChunksAndNetworkPackets() {
        val pcm = AudioRelayPcm()
        var start = 0
        for (frames in listOf(1, 220, 5, 215, 1, 219, 239)) {
            pcm.offer(mono(frames) { (start + it) * 20 - 10_000 }, 44_100, 1)
            start += frames
        }
        // The source ramp advances by 147/160 of a frame per output frame.
        repeat(4) { index ->
            assertMonoPacket(pcm) {
                ((index * 240 + it) * 147 * 20 - 10_000 * 160) / 160
            }
        }
    }

    @Test fun exactly20msAt44100StartsEvenWhenChunkDurationsRoundDown() {
        val pcm = AudioRelayPcm()
        pcm.offer(mono(437) { -1122 }, 44_100, 1)
        assertArrayEquals(ByteArray(960), packet(pcm))
        pcm.offer(mono(445) { -1122 }, 44_100, 1)
        // The 882 frames are exactly 20 ms, even though the floored durations sum to 19,999 us.
        assertMonoPacket(pcm) { -1122 }
    }

    @Test fun mono96kKeepsEveryOtherFrameEvenAtOddBlockBoundary() {
        val pcm = AudioRelayPcm()
        pcm.offer(mono(479) { it }, 96_000, 1)
        pcm.offer(mono(1443) { it + 479 }, 96_000, 1)
        repeat(4) { index ->
            assertMonoPacket(pcm) { (index * 240 + it) * 2 }
        }
    }

    @Test fun flushDropsPartialAndPendingChunksAndResetsInterpolation() {
        val pcm = AudioRelayPcm()
        pcm.offer(mono(500) { -700 }, 24_000, 1)
        pcm.offer(mono(500) { 200 }, 24_000, 1)
        assertMonoPacket(pcm) { -700 }
        pcm.flush()
        pcm.offer(mono(480) { 2 * it + 100 }, 24_000, 1)
        assertMonoPacket(pcm) { it + 100 }
        pcm.flush()
        assertArrayEquals(ByteArray(960), packet(pcm))
    }

    @Test fun malformedOffersDoNotDelayOrPolluteNextValidBlock() {
        val pcm = AudioRelayPcm()
        val samples = mono(1920) { -3 }
        for (rate in listOf(0, 7999, 384001)) pcm.offer(samples, rate, 1)
        for (channels in listOf(0, 3)) pcm.offer(samples, 48_000, channels)
        pcm.offer(ByteArray(0), 48_000, 1)
        pcm.offer(samples.copyOf(3839), 48_000, 1)
        pcm.offer(samples.copyOf(3838), 48_000, 2)
        pcm.offer(ByteArray(1024 * 1024 + 4), 48_000, 2)
        pcm.offer(mono(960) { 42 }, 48_000, 1)
        assertMonoPacket(pcm) { 42 }
    }

    @Test(expected = IllegalArgumentException::class)
    fun renderRejectsWrongPacketSize() {
        AudioRelayPcm().render(ByteArray(959))
    }

    @Test fun underrunPadsWithSilenceAndRebuffersBeforeResuming() {
        val pcm = AudioRelayPcm()
        pcm.offer(mono(1000) { 777 }, 48_000, 1)
        repeat(4) { assertMonoPacket(pcm) { 777 } }
        assertMonoPacket(pcm) { if (it < 40) 777 else 0 }
        pcm.offer(mono(240) { 12 }, 48_000, 1)
        assertArrayEquals(ByteArray(960), packet(pcm))
        pcm.offer(mono(720) { 34 }, 48_000, 1)
        assertMonoPacket(pcm) { 12 }
        assertMonoPacket(pcm) { 34 }
    }

    @Test fun slowReceiverKeepsNewest400msAndDoesNotRepeatStaleData() {
        val pcm = AudioRelayPcm()
        repeat(110) { index -> pcm.offer(mono(240) { index + 1 }, 48_000, 1) }
        for (expected in 31..110) assertMonoPacket(pcm) { expected }
        assertArrayEquals(ByteArray(960), packet(pcm))
    }

    @Test fun singleLargeDecoderBurstRetainsLatest400msOnFrameBoundaries() {
        val pcm = AudioRelayPcm()
        // A 480 ms stereo burst. Each channel has a different sign, so a misaligned cut is audible.
        pcm.offer(mono(23_040 * 2) { if (it % 2 == 0) it / 2 else -(it / 2) }, 48_000, 2)
        val remaining = 19_200
        val start = 23_040 - remaining
        repeat(remaining / 240) { packetIndex ->
            val bytes = ByteBuffer.wrap(packet(pcm)).order(ByteOrder.LITTLE_ENDIAN)
            repeat(240) { frame ->
                val expected = start + packetIndex * 240 + frame
                assertEquals(expected, bytes.short.toInt())
                assertEquals(-expected, bytes.short.toInt())
            }
        }
        assertArrayEquals(ByteArray(960), packet(pcm))
    }
}
