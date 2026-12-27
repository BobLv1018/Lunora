package com.lladlam.melox.core.lyrics

import org.junit.Assert.*
import org.junit.Test

class TtmlVoicesTest {
    private fun parse(body: String) = TtmlLyricsParser.parse("""
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <head><metadata><ttm:agent xml:id="a"/><ttm:agent xml:id="b"/></metadata></head>
          <body><div>$body</div></body>
        </tt>
    """.trimIndent())

    @Test fun overlappingAgentSpansBecomeSeparateTimedLeads() {
        val doc = parse("""
            <p begin="0s" end="6s"><span ttm:agent="a" begin="1s" dur="2s">甲</span><span ttm:agent="b" begin="2s" dur="3s">乙</span></p>
        """)
        assertEquals(listOf("甲", "乙"), doc.lines.map { it.text })
        assertEquals(listOf(1000L, 2000L), doc.lines.map { it.timeMs })
        assertEquals(listOf(LyricAgentAlignment.Normal, LyricAgentAlignment.Flipped), doc.lines.map { it.agent?.alignment })
        assertEquals(setOf(0, 1), LyricTimelineProcessor.activeTimedLineIndexes(doc, 2200))
        assertEquals(setOf(1), LyricTimelineProcessor.activeTimedLineIndexes(doc, 3200))
    }

    @Test fun nestedHarmonyKeepsItsOwnSideAndWordClock() {
        val doc = parse("""
            <p begin="1s" dur="2s" ttm:agent="a"><span begin="1s" dur="2s"><span begin="1s" dur="1s">甲</span><span ttm:role="x-bg x-vocal" ttm:agent="b"><span><span begin="1.5s" dur="500ms">(乙</span><span begin="2s" dur="2s">丙)</span></span></span></span></p>
            <p begin="3s" end="5s" ttm:agent="b">丁</p>
        """).withBackingDisplayTiming()
        val lead = doc.lines.first()
        assertEquals("甲", lead.text)
        assertEquals(LyricAgentAlignment.Normal, lead.agent?.alignment)
        val bg = lead.accompaniment.single().asDisplayLine()
        assertEquals("乙丙", bg.text)
        assertEquals(LyricAgentAlignment.Flipped, bg.agent?.alignment)
        assertEquals(listOf(1500L, 2000L), bg.syllables.map { it.startTimeMs })
        assertTrue(1600L in lead.voiceWindow() && 1600L in bg.voiceWindow())
        assertFalse(2000L in lead.voiceWindow())
        assertTrue(3999L in bg.voiceWindow())
        assertFalse(4000L in bg.voiceWindow())
        assertEquals(setOf(0, 1), LyricTimelineProcessor.activeTimedLineIndexes(doc, 3500))
        assertEquals(setOf(1), LyricTimelineProcessor.activeTimedLineIndexes(doc, 4000))
        assertFalse(1400L in bg.voiceWindow())
    }

    @Test fun standaloneBackingMatchesSingerWithoutCollapsingConcurrentLeads() {
        val doc = parse("""
            <p ttm:agent="b" ttm:role="x-bg" begin="800ms" dur="2s">(三)</p>
            <p ttm:agent="a" begin="1s" end="2s">一</p>
            <p ttm:agent="b" begin="1s" end="2s">二</p>
            <p ttm:role="x-bg" begin="5s" dur="1s">四</p>
        """).withBackingDisplayTiming()
        assertEquals(listOf("一", "二", "四"), doc.lines.map { it.text })
        val bg = doc.lines[1].accompaniment.single()
        assertEquals("三", bg.text)
        assertTrue(bg.precedesLead(doc.lines[1]))
        assertEquals(800L, bg.syllables.first().startTimeMs)
        assertEquals(setOf(1), LyricTimelineProcessor.activeTimedLineIndexes(doc, 900))
    }

    @Test fun separateHarmoniesAndTranslationDoNotLeakIntoPlainLead() {
        val line = parse("""
            <p begin="0s" dur="4s">主<span><span ttm:role="x-bg"><span begin="1s" dur="2s">上</span><span ttm:role="x-translation">译</span></span></span><span ttm:role="x-bg" begin="2s" dur="1s">下</span></p>
        """).withBackingDisplayTiming().lines.single()
        assertEquals("主", line.text)
        assertEquals(listOf("上", "下"), line.accompaniment.map { it.text })
        assertEquals("译", line.accompaniment.first().translation)
        assertNull(line.translation)
        val windows = line.accompaniment.map { it.asDisplayLine().voiceWindow() }
        assertEquals(1, windows.count { 1500L in it })
        assertEquals(2, windows.count { 2000L in it })
        assertEquals(0, windows.count { 3000L in it })
    }
}
