package com.lladlam.melox.ui.player

import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricSyllable
import org.junit.Assert.*
import org.junit.Test

class ShapedLyricTextTest {
    @Test fun accentsSurrogatesAndRepeatedWordsRetainTheirOriginalOffsets() {
        val line = LyricLine(0L, text = "y\u0301🎧 go go", syllables = listOf(
            LyricSyllable("y\u0301🎧", 100, 500), LyricSyllable("go", 520, 620),
            LyricSyllable("go", 800, 1000)))
        val slices = line.inkIntervals()
        assertEquals(listOf("y\u0301", "🎧", "g", "o", "g", "o"),
            slices.map { line.text.substring(it.offset, it.endOffset) })
        assertEquals(300L, slices.first().end)
        assertEquals(800L, slices[4].start)
        assertEquals(1000L, slices.last().end)
        assertEquals(0f, slices[4].progress(700), 0f)
        assertEquals(.5f, slices[4].progress(850), 0f)
        assertEquals(1f, slices[4].progress(1000), 0f)
    }

    @Test fun complexScriptsUseTheLayoutEngine() {
        for (sample in listOf("نور", "हवा", "שיר", "a\u0308", "🎵")) assertTrue(sample.requiresShaping())
        assertFalse("普通歌词 gyp".requiresShaping())
        assertTrue(LyricLine(0, text = "").inkIntervals().isEmpty())
    }

    @Test fun malformedDurationsAndMissingSyllablesDoNotLeaveOffsetsOutsideText() {
        val line = LyricLine(0L, text = "慢些", syllables = listOf(
            LyricSyllable("慢", 100, 50), LyricSyllable("些…", 510, 510), LyricSyllable("续", 1000, 1200)))
        val spans = line.inkIntervals()
        assertEquals(2, spans.size)
        assertEquals(2, spans.last().endOffset)
        assertEquals(1f, spans.last().progress(1000), 0f)
    }
}
