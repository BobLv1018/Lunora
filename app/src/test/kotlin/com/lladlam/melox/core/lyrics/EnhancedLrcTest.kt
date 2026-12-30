package com.lladlam.melox.core.lyrics

import org.junit.Assert.*
import org.junit.Test

class EnhancedLrcTest {
    @Test fun inlineJapaneseAndEndMarker() {
        val doc = LyricFileParser.parse("[03:00.000]<03:00.567>青<03:01.131>い<03:01.452>空<03:02.112>".toByteArray())
        val line = doc.lines.single()
        assertEquals("青い空", line.text)
        assertEquals(listOf(180567L, 181131L, 181452L), line.syllables.map { it.startTimeMs })
        assertEquals(listOf(181131L, 181452L, 182112L), line.syllables.map { it.endTimeMs })
        assertEquals(2112L, line.durationMs)
        assertEquals(LyricTimingKind.Precise, line.timingKind)
        assertEquals(LyricQuality.WordSynchronized, doc.quality)
        assertNull(doc.highlightedIndex(180200L, LyricHighlightStrategy.FirstSyllableOrLineStart))
        assertEquals(0, doc.highlightedIndex(180567L, LyricHighlightStrategy.FirstSyllableOrLineStart))
    }

    @Test fun offsetAndRepeatApplyToBothClocks() {
        val doc = LrcLyricsParser.parse("[offset:+100]\n[00:01.0][00:10.0]<00:01.2>one <00:01.45>two<00:02.00>")
        assertEquals(listOf(900L, 9900L), doc.lines.map { it.timeMs })
        assertEquals(listOf(1100L, 10100L), doc.lines.map { it.syllables.first().startTimeMs })
        assertEquals(10900L, doc.lines.last().syllables.last().endTimeMs)
        assertTrue(doc.lines.all { line -> line.syllables.joinToString("") { it.text } == "one two" })
    }

    @Test fun prefixLeadingMarkerAndAnnotations() {
        val doc = LrcLyricsParser.parse(
            "[00:02.00]A<00:02.50>B\n<00:03.00>你好<00:04.00>",
            "[00:02.00]<00:02.00>甲<00:02.50>乙",
            "[00:02.00]<00:02.00>a <00:02.50>b",
        )
        val first = doc.lines.first()
        assertEquals("AB", first.text)
        assertEquals(3000L, first.syllables.last().endTimeMs)
        assertEquals("甲乙", first.translation)
        assertEquals("a b", first.romanization)
        assertEquals(2, first.translationSyllables.size)
        assertEquals(2, first.romanizationSyllables.size)
        assertEquals(3000L, doc.lines.last().timeMs)
        assertEquals("你好", doc.lines.last().text)
    }

    @Test fun malformedTimingDoesNotCorruptTextOrOrdinaryLrc() {
        val doc = LrcLyricsParser.parse("[00:01.00]<00:02.1>A<00:01.5>B\n[00:04.00]C <3 <note>\n[00:05.00]<00:05.1>")
        assertEquals(listOf("AB", "C <3 <note>"), doc.lines.map { it.text })
        assertTrue(doc.lines.all { it.syllables.isEmpty() })
        assertFalse(doc.pseudoTimingAllowed)
    }

    @Test fun cachedImportsAreRestoredOnceWithoutChangingTheSource() {
        val cached = LyricsDocument(listOf(LyricLine(
            1200L, 2800L, "<00:01.25>u <00:02.10>v<00:02.25>",
            translation = "<00:01.25>甲<00:02.10>乙", romanization = "<00:01.25>U V",
            agent = LyricAgent("v1", "voice"), timingKind = LyricTimingKind.LineSynchronized,
        )))
        val fixed = LyricTimelineProcessor.process(cached)
        val line = fixed.lines.single()
        assertEquals("u v", line.text)
        assertEquals("甲乙", line.translation)
        assertEquals("U V", line.romanization)
        assertEquals(1250L, line.syllables.first().startTimeMs)
        assertEquals(2250L, line.syllables.last().endTimeMs)
        assertEquals("v1", line.agent?.id)
        assertEquals(LyricQuality.WordSynchronized, fixed.quality)
        assertEquals(fixed, LyricTimelineProcessor.process(fixed))
        assertTrue(cached.lines.single().text.startsWith("<"))
    }
}
