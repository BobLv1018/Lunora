package com.lladlam.melox.core.lyrics

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LyricClockIndexTest {
    private val strategy = LyricHighlightStrategy.FirstSyllableOrLineStart

    @Test fun preludeAndDelayedEntriesDoNotActivateOnTheirHeaders() {
        val doc = LyricsDocument(listOf(
            LyricLine(0, 9000, "go", listOf(LyricSyllable(" ", 0, 20), LyricSyllable("go", 6000, 9000))),
            LyricLine(7000, 6000, "sky", listOf(LyricSyllable("sky", 11000, 13000))),
            LyricLine(7500, 6000, "夢", listOf(LyricSyllable("夢", 12300, 13500))),
        ))
        assertNull(doc.highlightedIndex(5999, strategy))
        assertEquals(0, doc.highlightedIndex(6000, strategy))
        assertEquals(0, doc.highlightedIndex(8000, strategy))
        assertEquals(1, doc.highlightedIndex(11000, strategy))
        assertEquals(2, doc.highlightedIndex(12300, strategy))
        assertEquals(emptySet<Int>(), doc.clock().active(5000))
        assertEquals(setOf(0), doc.clock().active(8000))
        assertEquals(setOf(1,2), doc.clock().active(12500))
        assertEquals(2, doc.highlightedIndex(8000)) // independent line-only policy
    }

    @Test fun foregroundAndHarmonyCanBeSeparatedBySilence() {
        val doc = LyricsDocument(listOf(LyricLine(5000, 1000, "風", accompaniment = listOf(
            LyricAccompaniment(800, 1200, "ふう", listOf(LyricSyllable("ふう", 1000, 2000))),
            LyricAccompaniment(7000, 2000, "aah"),
        ))))
        val index = doc.clock()
        assertTrue(index.active(999).isEmpty())
        assertEquals(setOf(0), index.active(1000))
        assertTrue(index.active(2000).isEmpty())
        assertEquals(setOf(0), index.active(5999))
        assertTrue(index.active(6500).isEmpty())
        assertEquals(setOf(0), index.active(7000))
        assertTrue(index.active(9000).isEmpty())
        assertEquals(7000L, index.nextBoundary(6100))
    }

    @Test fun wordsAndTranslationsHaveTheirOwnBoundariesButDoNotRescroll() {
        val doc = LyricsDocument(listOf(LyricLine(0, 1500, "rising",
            syllables = listOf(LyricSyllable("ris",100,600), LyricSyllable("ing",600,1350)),
            translationSyllables = listOf(LyricSyllable("升",120,410), LyricSyllable("起",410,1400)),
            romanizationSyllables = listOf(LyricSyllable("ri",80,210)))))
        assertEquals(80L,doc.clock().nextEvent(0))
        assertEquals(100L,doc.clock().nextBoundary(0))
        assertEquals(120L,doc.clock().nextEvent(100))
        assertEquals(1400L,doc.clock().nextEvent(1350))
        assertEquals(1500L,doc.clock().nextBoundary(100))
        assertNull(doc.clock().nextEvent(1500))
    }

    @Test fun editedAndUntimedDocumentsCannotRetainAnEarlierIndex() {
        val doc = LyricsDocument(listOf(LyricLine(0, 1200, "مرحباً")))
        val shifted = doc.shiftedBy(1000)
        assertSame(doc.clock(),doc.clock())
        assertNotSame(doc.clock(),shifted.clock())
        assertEquals(setOf(0),doc.clock().active(10))
        assertTrue(shifted.clock().active(10).isEmpty())
        val plain = doc.copy(isUnsynchronized = true)
        assertNull(LyricTimelineProcessor.nextEventTimeMs(plain,0))
        assertTrue(LyricTimelineProcessor.activeTimedLineIndexes(plain,0).isEmpty())
    }

    @Test fun randomizedSeekBothWaysMatchesLinearScanForManyVoices() {
        val rng = Random(22)
        val lines = List(300) {
            LyricLine(rng.nextLong(0,500_000), rng.nextLong(1,12000), "test",
                accompaniment = List(rng.nextInt(3)) {
                    LyricAccompaniment(rng.nextLong(0,500_000),rng.nextLong(1,2000),"harmony")
                })
        }
        val clock = LyricsDocument(lines).clock()
        repeat(2000) {
            val now = rng.nextLong(-1000,520_000)
            val expected = lines.indices.filter { i ->
                val line = lines[i]
                now - line.timeMs in 0L until line.durationMs!! ||
                    line.accompaniment.any { voice -> now - voice.timeMs in 0L until voice.durationMs!! }
            }.toSet()
            assertEquals(expected,clock.active(now))
        }
    }

    @Test fun seekStartsTheActualVocalWithEitherDirectionOfCalibration() {
        val line = LyricLine(7000L, 5000L, "唱", listOf(
            LyricSyllable(" ", 7000L, 8000L), LyricSyllable("唱", 8000L, 12000L)))
        val doc = LyricsDocument(listOf(LyricLine(3000L, 3900L, "前"), line))
        for (offset in listOf(0L, 300L, -1100L, 5000L, -5000L)) {
            val target = line.seekPositionMs(offset)
            assertEquals(8000L - offset, target)
            assertEquals(1, doc.highlightedIndex(target + offset, strategy))
            assertEquals(setOf(1), doc.clock().active(target + offset))
        }
    }

    @Test fun lineSeeksStayNonNegativeAndNeverWrapAtTheEndOfTheClock() {
        val intro = LyricLine(150L, 1000L, "Intro")
        assertEquals(0L, intro.seekPositionMs(400L))
        assertEquals(1150L, intro.seekPositionMs(-1000L))
        assertEquals(Long.MAX_VALUE, intro.copy(timeMs = Long.MAX_VALUE - 3).seekPositionMs(-100L))
    }

    @Test fun longProgramDoesNotDiscardLastCues() {
        val doc = LyricsDocument(List(20_000) { i -> LyricLine(i*2000L, 1500L, "長い番組") })
        val index = doc.clock()
        repeat(20_000) {
            val i = (it * 2371) % 20_000
            assertEquals(setOf(i), index.active(i*2000L+30L))
            assertEquals(i*2000L + 1500L, index.nextBoundary(i*2000L))
        }
    }
}
