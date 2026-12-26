package com.lladlam.melox.core.recognition

import com.lladlam.melox.core.model.SearchSong
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class RecognitionPipelineTest {
    private fun candidate(id: Long, time: Long) =
        SongRecognitionResult(SearchSong(id, "Track $id", "Artist", "Album", artworkUrl = null), time)

    @Test fun rerankingRequiresIdentityAndConsistentPosition() {
        val input = listOf(candidate(10, 5000), candidate(20, 12000))
        assertEquals(listOf(20L, 10L), combineRecognitionResults(input,
            listOf(candidate(10, 21000), candidate(20, 15100)), 3000).map { it.song.id })
        assertEquals(input, combineRecognitionResults(input, listOf(candidate(21, 15000)), 3000))
        assertEquals(input, combineRecognitionResults(input, listOf(candidate(20, 55000)), 3000))
    }

    @Test fun sliceOnlyMatchRewindsToBeginningOfCapture() {
        val matches = combineRecognitionResults(emptyList(), listOf(candidate(1, 2000), candidate(2, 32000)), 4000)
        assertEquals(listOf(0L, 28000L), matches.map { it.startTimeMs })
    }

    @Test fun retryChoosesMusicInsteadOfSilentIntroAndImpulse() {
        val audio = FloatArray(6 * 8000) { if (it >= 24000) .08f else 0f }
        audio[327] = 1f
        assertEquals(24000, activeSliceStart(audio, 3))
        assertEquals(0, activeSliceStart(audio, 6))
    }

    @Test fun normalizationRejectsNearSilenceAndAvoidsClipping() {
        assertNull(prepareRecording(FloatArray(24000) { if (it % 2 == 0) .00001f else 0f }))
        val signal = FloatArray(24000) { if (it % 2 == 0) .152f else .148f }
        signal[140] = .21f
        val output = requireNotNull(prepareRecording(signal))
        assertEquals(0.0, output.average(), .00001)
        assertTrue(output.all { it in -.97f.. .97f })
    }

    @Test fun converterMixesStereoAveragesSixFramesAndSkipsPreRoll() {
        val pcm = ByteBuffer.allocate(6 * 18 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(6 * 18) { i ->
            val value = if (i < 48) -16000 else if (i % 6 == 5) 0 else 12288
            pcm.putShort(value.toShort()).putShort(0)
        }
        pcm.flip()
        val output = Mono8kBuffer(1, 1)
        output.append(pcm, 48000, 2, 0, false)
        assertArrayEquals(FloatArray(8) { .15625f }, output.finish(), .0001f)
    }

    @Test fun converterKeepsFractionalTimestampsAcrossDecoderBuffers() {
        val output = Mono8kBuffer(10, 5)
        val left = ByteBuffer.allocate(441 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(441) { left.putFloat(.35f) }
        left.flip()
        val chunk = left.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        chunk.limit(137 * 4)
        output.append(chunk, 44100, 1, 5000, true)
        left.position(chunk.limit())
        output.append(left, 44100, 1, 5000 + 137000000L / 44100, true)
        assertArrayEquals(FloatArray(80) { .35f }, output.finish(), .0001f)
    }
}
