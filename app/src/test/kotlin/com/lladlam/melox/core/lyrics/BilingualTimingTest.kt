package com.lladlam.melox.core.lyrics

import org.junit.Assert.*
import org.junit.Test

class BilingualTimingTest {
    @Test fun qqTranslationUsesItsOwnClock() {
        val row = QQMusicQrcLyricsParser.parse(
            primary = "[1000,3000]Stay (1000,1000)here(3000,1000)",
            translation = "[1000,3000]留在(1000,1100)这里(2100,1900)",
        ).lines.single()
        assertEquals(2100L, row.timedTranslation()!!.syllables.last().startTimeMs)
    }

    private val line = LyricLine(1000, 3000, "Stay here",
        listOf(LyricSyllable("Stay ", 1000, 2000), LyricSyllable("here", 3000, 4000)),
        translation = "留在这里")

    @Test fun preservesPauseAndLastNote() {
        val parts = line.timedTranslation()!!.syllables
        assertEquals(listOf(1000L, 1500L, 3000L, 3500L), parts.map { it.startTimeMs })
        assertEquals(2000L, parts[1].endTimeMs)
        assertEquals(4000L, parts.last().endTimeMs)
        assertEquals(line.translation, parts.joinToString("") { it.text })
    }

    @Test fun providerTimingWins() {
        val source = NeteaseLyricParser.parse(
            yrc = "[1000,3000](1000,1000,0)Stay (3000,1000,0)here",
            lrc = "",
            translatedYrc = "[1000,3000](1000,2100,0)留在(3100,900,0)这里",
        )
        val timed = source.lines.single().timedTranslation()!!
        assertEquals(3100L, timed.syllables.last().startTimeMs)
        assertEquals(LyricTimingKind.Precise, timed.timingKind)
    }

    @Test fun missingWordsUseLineWindowWithoutReplacingAuthoredLyrics() {
        val missing = line.copy(syllables = emptyList(), durationMs = null)
        val source = LyricsDocument(listOf(missing, line.copy(timeMs = 2600)))
        val display = source.withEnglishDisplayTiming()
        assertEquals(2600L, display.lines.first().timedTranslation()!!.syllables.last().endTimeMs)
        assertSame(source.lines.last(), display.lines.last())
        assertTrue(source.lines.first().syllables.isEmpty())
    }

    @Test fun skipPlainTextAndOtherLanguages() {
        val source = LyricsDocument(listOf(line.copy(syllables = emptyList())), isUnsynchronized = true)
        assertSame(source, source.withEnglishDisplayTiming())
        assertNull(line.copy(text = "纯中文").timedTranslation())
        assertNull(line.copy(translation = null).timedTranslation())
    }
}
