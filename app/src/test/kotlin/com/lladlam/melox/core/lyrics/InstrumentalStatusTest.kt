package com.lladlam.melox.core.lyrics

import org.junit.Assert.*
import org.junit.Test

class InstrumentalStatusTest {
    @Test fun explicitMarkerHasNoArtificialTimeline() {
        for (text in listOf("纯音乐，请欣赏", "此歌曲為沒有填詞的純音樂，請您欣賞", "Instrumental")) {
            val doc = LyricTimelineProcessor.process(LrcLyricsParser.parse("[00:00.00]$text").withoutPlaceholderLyrics())
            assertTrue(doc.instrumental)
            assertTrue(doc.lines.isEmpty())
            assertEquals(InstrumentalMessage, doc.emptyMessage)
            assertNull(doc.highlightedIndex(3000))
        }
    }

    @Test fun ordinaryMissingAndRealLyricsStayDistinct() {
        for (text in listOf("", "暂无歌词", "此歌曲为DJ舞曲请您欣赏")) {
            assertFalse(LrcLyricsParser.parse(text).instrumental)
        }
        val doc = LrcLyricsParser.parse("[00:01]纯音乐\n[00:02]我在听纯音乐").withTrackVersion("歌 (Instrumental)")
        assertFalse(doc.instrumental)
        assertEquals("我在听纯音乐", doc.lines.single().text)
    }

    @Test fun onlyVersionLabelsQualify() {
        val empty = LyricsDocument(emptyList())
        for (title in listOf("Rain (Instrumental)", "曲名（伴奏版）", "曲目 - Off Vocal"))
            assertTrue(empty.withTrackVersion(title).instrumental)
        for (title in listOf("我的伴奏者", "Instrumental Love", "无名"))
            assertFalse(empty.withTrackVersion(title).instrumental)
    }
}