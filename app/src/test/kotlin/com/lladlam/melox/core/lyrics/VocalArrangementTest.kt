package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.lyrics.LyricAgentAlignment.*
import org.junit.Assert.*
import org.junit.Test

class VocalArrangementTest {
    private fun arrange(lrc: String, artist: String = "") =
        NeteaseLyricParser.parse(lrc = lrc, yrc = "").withVocalArrangement(artist)

    @Test fun keepsSideThroughSeveralLinesAndCentersGroup() {
        val doc = arrange("[00:01]男：向北\n[00:02]走过一座桥\n[00:04]（女）向南\n[00:06]合：河上相遇\n[00:08]男：回头")
        assertEquals(listOf(Normal,Normal,Flipped,Center,Normal), doc.lines.map { it.agent?.alignment })
        assertEquals(listOf("向北","走过一座桥","向南","河上相遇","回头"),doc.lines.map { it.text })
    }

    @Test fun recognizesArtistSectionsAndIndependentThirdVoice() {
        val doc = arrange("[00:01][Verse 1: Dawn]\n[00:02]Light\n[00:04]Rain: Blue\n[00:05]Sky：Wind\n[00:07]Rain: More\n[00:08]All: Day", "Dawn / Rain & Sky")
        assertEquals(listOf("Dawn","Rain","Sky","Rain","All"),doc.lines.map { it.agent?.name })
        assertEquals(listOf(Normal,Flipped,Normal,Flipped,Center),doc.lines.map { it.agent?.alignment })
        assertEquals(2000L, doc.lines.first().timeMs)
    }

    @Test fun parallelLrcHasEqualTimeAndEnglishWords() {
        val doc = arrange("[00:01]A: On the road\n[00:01]B: In the sky\n[00:04]合: Meet me").withEnglishDisplayTiming()
        assertEquals(listOf(3000L,3000L),doc.lines.take(2).map { it.durationMs })
        assertTrue(doc.lines.all { it.syllables.isNotEmpty() })
        assertEquals(setOf(0,1),LyricTimelineProcessor.activeTimedLineIndexes(doc,3999))
        assertEquals(setOf(2),LyricTimelineProcessor.activeTimedLineIndexes(doc,4000))
    }

    @Test fun labelsDoNotStealWordTimingOrTranslation() {
        val doc = NeteaseLyricParser.parse(yrc = "[1000,1200](1000,80,0)男：(1080,1120,0)North\n[2500,900](2500,900,0)女：South",
            lrc = "", translatedLrc = "[00:01]男：北\n[00:02.50]女：南").withVocalArrangement("")
        assertEquals(1080L,doc.lines.first().syllables.single().startTimeMs)
        assertEquals("South",doc.lines.last().syllables.single().text)
        assertEquals("南",doc.lines.last().translation)
        assertEquals(Flipped,doc.lines.last().timedTranslation()?.agent?.alignment)
    }

    @Test fun noAlternationOnSoloOrTranslatedLrc() {
        val doc = LrcLyricsParser.parse("[00:01]作词：山\n[00:02]Time: 12:30\n[00:02]十二点半\n[00:04]（回忆）")
        assertSame(doc,doc.withVocalArrangement("山 / 海"))
        val plain = LrcLyricsParser.parse("男：雨\n女：风")
        assertSame(plain,plain.withVocalArrangement(""))
    }

    @Test fun ttmlAgentsGroupsBackingAndUnlistedVoices() {
        val doc = TtmlLyricsParser.parse("""
          <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
            <head><metadata>
              <ttm:agent xml:id="s"><ttm:name>青</ttm:name></ttm:agent>
              <ttm:agent xml:id="g" type="group"/>
              <ttm:agent xml:id="t"><ttm:name>蓝</ttm:name></ttm:agent>
            </metadata></head>
            <body><div ttm:agent="s">
              <p begin="1s" end="4s">来<span ttm:role="x-bg" ttm:agent="t" begin="600ms" end="2s">(远方)</span></p>
              <p begin="2s" end="4s" ttm:agent="t">去</p>
              <p begin="4s" end="6s" ttm:agent="w">路</p>
              <p begin="6s" end="8s" ttm:agent="g">合唱</p>
            </div></body>
          </tt>""".trimIndent()).withVocalArrangement("")
        assertEquals(listOf(Normal,Flipped,Normal,Center), doc.lines.map { it.agent?.alignment })
        val backing = doc.lines.first().accompaniment.single()
        assertEquals("远方", backing.text)
        assertEquals("蓝",backing.agent?.name)
        assertEquals(600L, backing.timeMs)
        assertEquals(setOf(0),LyricTimelineProcessor.activeTimedLineIndexes(doc,780))
        assertEquals(setOf(0,1),LyricTimelineProcessor.activeTimedLineIndexes(doc,2400))
    }

    @Test fun qrcAndUnlabelledBackingFaceTheLead() {
        val q = QQMusicQrcLyricsParser.parse(primary = "[1000,1200]唱(1000,500)\n[bg:1300,600]回(1300,300)音(1600,300)\n[2400,1000]：去(2400,400)")
        val d = q.withVocalArrangement("")
        val bg = d.lines.first().accompaniment.single()
        assertEquals(Flipped, bg.agent?.alignment)
        assertEquals(1300L,bg.syllables.first().startTimeMs)
        assertEquals(Normal,q.lines.first().accompaniment.single().agent?.alignment)
    }

    @Test fun overlapRequiresRealWordTimingAndSufficientDuration() {
        fun row(time: Long, text: String) = LyricLine(time,2000,text,listOf(LyricSyllable(text,time,time+2000)))
        val d = LyricsDocument(listOf(row(0,"来"),row(1000,"回"),row(2900,"走"))).withVocalArrangement("")
        assertEquals(Flipped,d.lines[1].agent?.alignment)
        assertNull(d.lines[2].agent)
    }
}
