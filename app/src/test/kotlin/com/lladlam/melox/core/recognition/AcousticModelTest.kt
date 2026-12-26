package com.lladlam.melox.core.recognition

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class AcousticModelTest {
    // Original, deterministic polyphonic signals. No recordings or network calls.
    private fun song(seed: Int): FloatArray {
        val random = Random(seed)
        val notes = IntArray(96) { random.nextInt(125, 1150) }
        return FloatArray(12 * 8000) { sample ->
            val beat = sample / 2000
            val t = 2 * PI * sample / 8000
            val a = t * notes[beat]
            val b = t * notes[48 + beat / 2]
            (.24 * sin(a) + .12 * sin(2 * a) + .06 * sin(3 * a) +
                .19 * sin(b) + .11 * sin(2 * b) + .12 * sin(t * notes[72 + beat / 4])).toFloat()
        }
    }

    @Test fun noisyQueriesAreAlignedAndUnknownTracksRejected() {
        val songs = List(7, ::song)
        val models = songs.take(6).map { checkNotNull(AcousticModel.train(it)) }
        val random = Random(421)
        var correct = 0
        var falseMatches = 0
        for (id in songs.indices) {
            val source = songs[id]
            for (seconds in listOf(3, 6, 9)) repeat(5) {
                val start = random.nextInt(400, (12 - seconds) * 8000)
                val audio = FloatArray(seconds * 8000) { i ->
                    val n = start + i
                    .16f * (source[n] + .18f * source[n - 376] + .12f * (random.nextFloat() - .5f)) + .04f
                }
                val query = AcousticModel.features(checkNotNull(prepareRecording(audio)))
                val ranked = models.mapIndexedNotNull { i, m ->
                    AcousticModel.best(m, query)?.let { i to it }
                }.sortedBy { it.second.error }
                val first = ranked.firstOrNull() ?: return@repeat
                if (AcousticModel.confident(first.second, ranked.getOrNull(1)?.second)) {
                    if (first.first == id && abs(first.second.offsetMs - start / 8) <= 80) correct++ else falseMatches++
                }
            }
        }
        println("Simulated matches with correct position: $correct/90, false positives $falseMatches")
        assertEquals(0, falseMatches)
        assertTrue(correct >= 85)
    }

    @Test fun ambiguousShortSilentAndConstantSamplesAreRejected() {
        val hit = AcousticModel.Hit(320L, .11f)
        assertFalse(AcousticModel.confident(hit, hit.copy(error = .13f)))
        assertNull(prepareRecording(FloatArray(24000) { .4f }))
        assertNull(prepareRecording(floatArrayOf(Float.NaN)))
        assertNull(AcousticModel.train(FloatArray(48000)))
        val reference = checkNotNull(AcousticModel.train(song(42)))
        assertNull(AcousticModel.best(reference, LongArray(3)))
        assertNull(AcousticModel.best(reference, LongArray(75)))
    }
}
