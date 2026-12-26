package com.lladlam.melox.ui.player

import com.lladlam.melox.core.lyrics.*
import org.junit.Assert.*
import org.junit.Test

class ListeningContinuityTest {
    @Test fun coverAndRecordUseTheSameReversiblePath() {
        assertEquals(0f, recordRevealFraction(Float.NaN), 0f)
        for (i in -100..1100) {
            val t = i / 1_000f
            val travel = recordRevealFraction(t)
            assertTrue(travel in 0f..1f)
            assertTrue(recordRevealFraction(t + .001f) >= travel)
            for (angle in listOf(0f, 22f, 179.99f, 180f, 180.01f, 337f, 359.99f)) {
                val current = recordRotation(angle, travel)
                val next = recordRotation(angle, recordRevealFraction(t + .001f))
                assertTrue(kotlin.math.abs(next - current) < 1f)
                assertEquals(current, recordRotation(angle, recordRevealFraction(1f - (1f - t))), .0002f)
                assertTrue(kotlin.math.abs(current) <= 180f)
            }
        }
        assertEquals(-20f, recordRotation(340f, 1f), .001f)
        assertEquals(0f, recordRotation(26f, 0f), 0f)
        assertEquals(0f, recordRotation(Float.NaN, 1f), 0f)
    }

    @Test fun simulatedDayOfTicksRetainsOneIndexPerSongAndIndependentVocalBoundaries() {
        // No wall-clock sleeps or audio. Sample a day at 25 Hz including queue
        // wraparound, seeks across the first vocal, overlapping voices and pauses.
        val rows = 120
        val span = 1_800L
        val song = LyricsDocument(List(rows) { i ->
            val t = i * span
            LyricLine(t, 1_400L, "A字", listOf(LyricSyllable("A", t + 200, t + 960),
                LyricSyllable("字", t + 960, t + 1_400)),
                accompaniment = listOf(LyricAccompaniment(t + 1_600, 600, "声",
                    listOf(LyricSyllable("声", t + 1_600, t + 2_200)))))
        })
        val clock = song.clock()
        val rotor = RecordRotor()
        val length = rows * span
        var lastAngle = 0f
        repeat(24 * 60 * 60 * 25) { tick ->
            val absolute = tick * 40L
            val time = absolute % length
            val row = (time / span).toInt()
            val delta = time % span
            val active = LyricTimelineProcessor.activeTimedLineIndexes(song, time)
            val index = song.highlightedIndex(time, LyricHighlightStrategy.FirstSyllableOrLineStart)
            check(index == (if (delta < 200) (row - 1).takeIf { it >= 0 } else row))
            val lead = delta in 200L until 1_400L || delta >= 1_600L
            val tail = row > 0 && delta < 400
            check(active.contains(row) == lead && active.contains(row - 1) == tail)
            check(active.size == (if (lead) 1 else 0) + (if (tail) 1 else 0))
            check((clock.nextEvent(time) ?: Long.MAX_VALUE) > time)
            check(song.clock() === clock)
            val angle = rotor.advance(.04f, tick % 3_000 < 2_900, when (row % 3) {
                0 -> 8f
                1 -> 22f
                else -> 48f
            })
            check(angle >= 0f && angle < 360f && (angle - lastAngle + 360f) % 360f < 1.81f)
            lastAngle = angle
        }
        assertTrue(rotor.stopped)
        assertNotSame(clock, song.copy().clock())
        assertSame(clock, song.clock())
    }
}
