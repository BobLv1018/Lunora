package com.lladlam.melox.playback

import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricSyllable
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.NeteaseLyricParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XiaomiRearLyricsTest {
    private val lines = (1L..5L).map { LyricLine(timeMs = 60_000 + it * 1010, text = "第${it}句") }
    private val song = LyricsDocument(lines)

    @Test fun sortsAndAlignsToTheFirstAudibleSyllable() {
        val first = LyricLine(500, text = "Start", syllables = listOf(
            LyricSyllable(" ", 500, 600), LyricSyllable("Start", 2_430, 3_400),
        ))
        val mixed = LyricsDocument(lines.reversed() + first)
        val lrc = requireNotNull(xiaomiRearLrc(mixed, 250))
        assertEquals("[00:02.180]Start", lrc.lineSequence().first())
        assertEquals("[01:04.800]第5句", lrc.lineSequence().last())
        assertEquals(listOf(2_180L) + lines.map { it.timeMs - 250 }, NeteaseLyricParser.parseLrc(lrc).map { it.timeMs })
        assertEquals("[00:02.680]Start", xiaomiRearLrc(mixed, -250)?.lineSequence()?.first())
    }

    @Test fun keepsUnicodeAndPreventsInjectedTimeTags() {
        val line = LyricLine(75, text = " 春日 🎵\n[01:01.00]雨  ")
        val timed = requireNotNull(xiaomiRearLrc(LyricsDocument(lines + line), 100))
        assertEquals("[00:00.000]春日 🎵 ［01:01.00］雨", timed.lineSequence().first())
        assertEquals(6, timed.lines().size)
    }

    @Test fun mergesSimultaneousVocalsAndDoesNotPadShortSongs() {
        val duplicate = lines.first().copy(text = "合唱")
        val lrc = requireNotNull(xiaomiRearLrc(LyricsDocument(lines + duplicate), 0))
        assertEquals("[01:01.010]第1句 / 合唱", lrc.lineSequence().first())
        assertEquals(5, lrc.lines().size)
        assertNull(xiaomiRearLrc(LyricsDocument(lines.take(4) + duplicate), 0))
        assertNull(xiaomiRearLrc(LyricsDocument(lines.take(4) + LyricLine(400, text = "  ")), 0))
    }

    @Test fun suppressesInstrumentalsPlainTextAndOversizedDocuments() {
        assertNull(xiaomiRearLrc(song.copy(instrumental = true), 0))
        assertNull(xiaomiRearLrc(song.copy(isUnsynchronized = true), 0))
        assertNull(xiaomiRearLrc(LyricsDocument(lines.map { it.copy(text = "文".repeat(15_000)) }), 0))
        assertEquals(5, xiaomiRearLrc(song, 0)?.lines()?.size)
    }
}
