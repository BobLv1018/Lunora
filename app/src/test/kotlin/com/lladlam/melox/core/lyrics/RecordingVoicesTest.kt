package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.lyrics.LyricAgentAlignment.*
import org.junit.Assert.*
import org.junit.Test

class RecordingVoicesTest {
    private val mid = "001h9TH239Bi4i"
    private val title = "献给风和蝉鸣"
    private val artist = "WOVOP / 洛天依 / 乐正绫"
    private val timings = listOf(
        11170,14700,27750,30620,33380,36250,39090,41920,44750,47540,50350,53200,
        56020,58850,61680,64480,78526,81436,84266,87086,89906,92746,95546,98326,
        101126,103976,106796,109686,112456,115326,118176,120966,123816,126536,
        129416,132236,135076,137916,140656,143536,146326,152006,154786,
    )
    // Same timing and response lengths as QQ, synthetic words only.
    private val raw = QQMusicQrcLyricsParser.parse(timings.joinToString("\n") { ms ->
        val text = when (ms) {
            33380,36250,101126,103976 -> "山川湖海天空"
            39090,106796 -> "山川湖海和天空"
            else -> "测试"
        }
        "[$ms,2500]" + text.mapIndexed { i, c -> "$c(${ms + i * 300},300)" }.joinToString("")
    })

    private fun LyricsDocument.voices() = withVocalArrangement(artist).withRecordingVoices(title, artist, mid)

    @Test fun qrcWithoutTagsKeepsBothSidesAndChorusDespiteMissingLines() {
        val result = raw.voices()
        assertEquals(43, result.lines.size)
        assertEquals(listOf("洛天依", "乐正绫", "洛天依", "乐正绫"), result.lines.take(4).map { it.agent?.name })
        assertEquals(listOf(41920L,109686L,154786L), result.lines.filter { it.agent?.alignment == Center }.map { it.timeMs })
        assertEquals(listOf(Flipped,Normal,Center), result.lines.takeLast(3).map { it.agent?.alignment })
        assertEquals(result.lines.drop(1), raw.copy(lines = raw.lines.drop(1)).voices().lines)
        assertTrue(raw.lines.all { it.agent?.alignment == Normal })
    }

    @Test fun responseUsesTheSharedSyllablesOnBothClocks() {
        val responses = raw.voices().lines.filter { it.accompaniment.isNotEmpty() }
        assertEquals(6,responses.size)
        for (line in responses) {
            val echo = line.accompaniment.single()
            assertEquals(Normal,line.agent?.alignment)
            assertEquals(Flipped,echo.agent?.alignment)
            assertEquals(line.syllables.takeLast(2), echo.syllables.take(2))
            assertEquals(echo.syllables.first().startTimeMs,echo.timeMs)
            assertEquals(echo.syllables.last().endTimeMs,echo.timeMs + echo.durationMs!!)
        }
    }

    @Test fun fullerTimelineAndLineTimedFallbackKeepTheirOwnAnchors() {
        val full = raw.lines.map { it.copy(agent = null, syllables = emptyList()) } +
            LyricLine(149100,2800,"测试")
        val result = LyricsDocument(full.sortedBy { it.timeMs }).withRecordingVoices(title,artist,null)
        assertEquals(listOf(Normal,Flipped,Normal,Center),result.lines.takeLast(4).map { it.agent?.alignment })
        val call = result.lines.first { it.timeMs == 33380L }
        assertTrue(call.accompaniment.single().timeMs in 33381L..35879L)
    }

    @Test fun preserveAuthoredPartsRemixesAndUnrelatedLyrics() {
        val authored = raw.copy(lines = listOf(raw.lines.first().copy(agent = LyricAgent("v1","甲"))) + raw.lines.drop(1))
        assertSame(authored,authored.withRecordingVoices(title,artist,mid))
        assertSame(raw,raw.withRecordingVoices(title,artist,"001kahQt1ZHSm5"))
        assertSame(raw,raw.withRecordingVoices(title,"其他歌手",null))
        val unrelated = raw.copy(lines = raw.lines.take(10))
        assertSame(unrelated,unrelated.withRecordingVoices(title,artist,mid))
    }
}
