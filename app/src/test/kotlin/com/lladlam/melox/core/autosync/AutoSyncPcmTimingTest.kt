package com.lladlam.melox.core.autosync

import android.media.AudioFormat
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricSyllable
import com.lladlam.melox.core.lyrics.LyricsDocument
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class AutoSyncPcmTimingTest {
    private fun decode(
        format: Int,
        channels: Int,
        vararg inputs: Pair<Long, ByteBuffer>,
        endMs: Long = 2_000L,
    ): FloatArray {
        val result = ArrayList<Float>()
        val resampler = AutoSyncStreamingResampler(16000, 16000) { block, n ->
            repeat(n) { result += block[it] }
        }
        val converter = AutoSyncAudioDecoder.PcmConverter()
        for ((pts, input) in inputs) {
            converter.consume(input, channels, format, 16000, pts, 1_000L, endMs, resampler)
        }
        resampler.finish()
        return result.toFloatArray()
    }

    private fun packed(vararg samples: Int): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(1 + 3 * samples.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(42)
        for (value in samples) repeat(3) { buffer.put((value shr (8 * it)).toByte()) }
        buffer.flip()
        buffer.position(1)
        return buffer
    }

    @Test fun signed24BitStereoRetainsSignAndSub16BitDifferences() {
        val pcm = packed(-8388608,-8388608,4194304,0,-12,14,8388607,8388607)
        assertArrayEquals(
            floatArrayOf(-1f,.25f,1f / 8388608f,8388607f / 8388608f),
            decode(AudioFormat.ENCODING_PCM_24BIT_PACKED, 2, 1_000_000L to pcm), 0f,
        )
    }

    @Test fun stereo32BitDoesNotOverflowBeforeMixing() {
        val pcm = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        pcm.putInt(Int.MIN_VALUE).putInt(Int.MIN_VALUE).putInt(Int.MAX_VALUE).putInt(Int.MAX_VALUE)
        pcm.putInt(1 shl 30).putInt(0).flip()
        assertArrayEquals(floatArrayOf(-1f,1f,.25f),
            decode(AudioFormat.ENCODING_PCM_32BIT, 2, 1_000_000L to pcm), 0f)
    }

    @Test fun croppedStartsPtsGapsAndRepeatedPacketsStayOnTheOriginalClock() {
        val results = decode(
            AudioFormat.ENCODING_PCM_24BIT_PACKED, 1,
            999_875L to packed(-8,-4,1,2,3,4),
            1_000_125L to packed(3,4,5),
            1_000_500L to packed(9,10,11,12,13,14,15,16,17),
            endMs = 1_001L,
        )
        val expected = listOf(1,2,3,4,5,0,0,0,9,10,11,12,13,14,15,16)
        assertArrayEquals(expected.map { it / 8388608f }.toFloatArray(), results, 0f)
    }

    @Test fun otherPcmFormatsHandleOffsetsAndNonFiniteSamples() {
        val pcm = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        pcm.putFloat(Float.NaN).putFloat(.375f).putFloat(1.5f).flip()
        assertArrayEquals(floatArrayOf(0f,.375f,1f),
            decode(AudioFormat.ENCODING_PCM_FLOAT, 1, 1_000_000L to pcm), 0f)
        val shorts = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        shorts.putShort(-32768).putShort(16384).flip()
        assertArrayEquals(floatArrayOf(-1f,.5f),
            decode(AudioFormat.ENCODING_PCM_16BIT, 1, 1_000_000L to shorts), 0f)
        val bytes = ByteBuffer.wrap(byteArrayOf(1,0,-128,-64),1,3)
        assertArrayEquals(floatArrayOf(-1f,0f,.5f),
            decode(AudioFormat.ENCODING_PCM_8BIT, 1, 1_000_000L to bytes), 0f)
    }

    @Test fun invalidPcmDoesNotStartUnboundedOutput() {
        assertTrue(runCatching {
            decode(AudioFormat.ENCODING_PCM_24BIT_PACKED, 2, 1_000_000L to packed(1))
        }.isFailure)
        assertTrue(runCatching {
            decode(AudioFormat.ENCODING_PCM_24BIT_PACKED, 1, 99_000_000L to packed(1), endMs = Long.MAX_VALUE)
        }.isFailure)
    }

    @Test fun equalTimesChooseTheNextDistinctOnsetAndRespectVocalDuration() {
        val lines = listOf(
            LyricLine(1000, null, "主唱"), LyricLine(1000, 3200, "副声部"),
            LyricLine(1000, 600, "短句"), LyricLine(3000, null, "下一句"),
            LyricLine(6000, null, "超出尾端"),
        )
        val document = LyricsDocument(lines)
        fun clip(i: Int) = AutoSyncCoordinator.windowFor(document, i, lines[i], 5000L)
        assertEquals(700L to 3300L, clip(0))
        assertEquals(700L to 4500L, clip(1))
        assertEquals(700L to 1900L, clip(2))
        assertEquals(2700L to 5000L, clip(3))
        assertNull(clip(4))
        assertNotEquals(AutoSyncTimelineStore.sourceHash(document),
            AutoSyncTimelineStore.sourceHash(document.copy(lines = lines.map { it.copy(durationMs = null) })))
    }

    @Test fun untimedTextAndAuthoredTimingDoNotStartAnalysis() {
        val line = LyricLine(1000, null, "主唱")
        val base = LyricsDocument(listOf(line))
        assertTrue(AutoSyncCoordinator.canAlign(base))
        assertFalse(AutoSyncCoordinator.canAlign(base.copy(isUnsynchronized = true)))
        assertFalse(AutoSyncCoordinator.canAlign(LyricsDocument(emptyList())))
        val authored = line.copy(syllables = listOf(LyricSyllable("主唱", 1000L, 2400L)))
        assertFalse(AutoSyncCoordinator.canAlign(LyricsDocument(listOf(authored))))
    }
}
