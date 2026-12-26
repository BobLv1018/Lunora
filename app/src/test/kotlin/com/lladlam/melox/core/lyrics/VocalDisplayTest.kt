package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.lyrics.LyricAgentAlignment.*
import org.junit.Assert.*
import org.junit.Test

class VocalDisplayTest {
    private fun song(vararg rows: String) = LyricsDocument(rows.mapIndexed { i, s ->
        LyricLine(1000L * i, 1000L, s, timingKind = LyricTimingKind.LineSynchronized)
    })
    private fun LyricsDocument.show(artist: String = "", brackets: Boolean = true, estimate: Boolean = true) =
        arrangeVocals("Any song", artist, null, brackets, estimate)

    @Test fun genericOnEverySource() {
        for (source in LyricSource.entries) {
            val original = song("甲：光", "乙：雨", "丙：云", "合：再见").copy(source = source)
            val result = original.show()
            assertEquals(listOf(Normal, Flipped, Normal, Center), result.lines.map { it.agent?.alignment })
            assertEquals(listOf("光", "雨", "云", "再见"), result.lines.map { it.text })
            assertEquals("乙：雨", original.lines[1].text)
        }
    }

    @Test fun bracketAndHarmonyKeepAuthoredClock() {
        val rows = listOf(LyricLine(1000, 4000, "Sing"), LyricLine(1500, 900, "(echo)",
            listOf(LyricSyllable("(echo)", 1500, 2400))), LyricLine(2500, 1100, "和声：回应"))
        val main = LyricsDocument(rows).show().lines.single()
        assertEquals(listOf(1500L, 2500L), main.accompaniment.map { it.timeMs })
        assertEquals(listOf("echo", "回应"), main.accompaniment.map { it.text })
        assertEquals(1500L, main.accompaniment.first().syllables.single().startTimeMs)
        assertEquals(4000L, main.durationMs)
    }

    @Test fun inlineMultipleResponses() {
        val words = listOf("来", "（喔）", "去", "(hey)").mapIndexed { i, s ->
            LyricSyllable(s, 500L * i, 500L * (i + 1))
        }
        val line = LyricLine(0, 2000, "来（喔）去(hey)", words, translation = "come and go")
        val main = LyricsDocument(listOf(line)).show().lines.single()
        assertEquals("来去", main.text)
        assertEquals(listOf("来", "去"), main.syllables.map { it.text })
        assertEquals(listOf("喔", "hey"), main.accompaniment.map { it.text })
        assertEquals(listOf(500L, 1500L), main.accompaniment.map { it.timeMs })
        assertEquals("come and go", main.translation)
    }

    @Test fun sectionLabelsInheritAndHarmonyDoesNotStealNextLead() {
        val result = song("[Verse 1: Dawn]", "Rain", "Dusk: Moon", "[Harmony]", "Night", "Stars")
            .show("Dawn feat. Dusk")
        assertEquals(listOf("Rain", "Moon", "Stars"), result.lines.map { it.text })
        assertEquals(Normal, result.lines[1].accompaniment.single().agent?.alignment)
        assertEquals(Flipped, result.lines.last().agent?.alignment)
    }

    @Test fun explicitMultipleTurnsOnOneLine() {
        val lines = song("男：东 女：西 合：南北").show().lines
        assertEquals(listOf("东", "西", "南北"), lines.map { it.text })
        assertEquals(listOf(Normal, Flipped, Center), lines.map { it.agent?.alignment })
        assertTrue(lines.zipWithNext().all { (a,b) -> a.timeMs < b.timeMs })
    }

    @Test fun inlineArtistNamesIncludingRegexPunctuation() {
        val lines = song("N. One: day S(2): night").show("N. One ／ S(2)").lines
        assertEquals(listOf("day", "night"), lines.map { it.text })
        assertEquals(listOf(Normal, Flipped), lines.map { it.agent?.alignment })
    }

    @Test fun soloAndCreditSafeguards() {
        assertTrue(song("作词：小七", "A song", "A line").show("Solo").lines.all { it.agent == null })
        assertTrue(song("演唱：云", "去", "来").show("云 / 制作人").lines.all { it.agent == null })
        assertEquals(3, song("唱", "（间奏）", "（副歌）").show().lines.size)
    }

    @Test fun estimateDoesNotAssignRealNames() {
        val result = song("演唱：北、南", "去", "来", "回").show()
        assertEquals(listOf(null, Normal, Flipped, Normal), result.lines.map { it.agent?.alignment })
        assertTrue(result.lines.all { it.agent?.name.isNullOrEmpty() })
        assertFalse(song("去", "来").show("北 & 南", estimate = false).hasVocalParts())
    }

    @Test fun sameTimeTranslatedLyricsDoNotAlternate() {
        val lines = LyricsDocument(listOf(LyricLine(0, text = "Morning", translation = "早晨"),
            LyricLine(0, text = "早晨"), LyricLine(2000, text = "Night"))).show("Left + Right").lines
        assertEquals(listOf(Normal, Normal, Flipped), lines.map { it.agent?.alignment })
    }

    @Test fun unsyncedRetainsManualScroll() {
        val doc = LrcLyricsParser.parse("男：雨\n女：风\n和声：云").show()
        assertTrue(doc.isUnsynchronized)
        assertEquals(Flipped, doc.lines.last().agent?.alignment)
        assertEquals("云", doc.lines.last().accompaniment.single().text)
        assertNull(doc.highlightedIndex(1000L))
    }

    @Test fun providerPartsHavePriority() {
        val singer = LyricAgent("v2", "Lily", Flipped)
        val bg = LyricAccompaniment(1200, 300, "hey", agent = LyricAgent("v1", "Sky", Normal))
        val line = LyricLine(0, 2000, "Hi", agent = singer, accompaniment = listOf(bg))
        val doc = LyricsDocument(listOf(line, LyricLine(2000, text = "Bye"))).show("Sky & Lily")
        assertTrue(doc.hasVocalParts())
        assertEquals(line, doc.lines.first())
        assertNull(doc.lines.last().agent)
    }

    @Test fun completeTtmlRetainsBothAgentsAndBackingClocks() {
        val xml = checkNotNull(javaClass.getResourceAsStream("/teyvat.ttml"))
            .bufferedReader().use { it.readText() }
        val original = TtmlLyricsParser.parse(xml)
        val shown = original.show("North / South")
        assertTrue(shown.lines.any { it.agent?.alignment == Flipped })
        assertTrue(shown.lines.any { it.agent?.alignment == Normal })
        assertTrue(shown.lines.any { it.accompaniment.isNotEmpty() })
        assertEquals(original.lines.map { it.agent }, shown.lines.map { it.agent })
        assertEquals(original.lines.flatMap { it.accompaniment }.map { it.timeMs },
            shown.lines.flatMap { it.accompaniment }.map { it.timeMs })
    }

    @Test fun explicitHarmonyWorksWithoutParenthesesOption() {
        val doc = song("山（远）", "(sky)", "BGV: low").show(brackets = false)
        assertEquals(listOf("山（远）", "(sky)"), doc.lines.map { it.text })
        assertEquals("low", doc.lines.last().accompaniment.single().text)
    }

    @Test fun batchEditsCanBeRestoredAndSkipDifferentTranscript() {
        val doc = song("春", "秋", "日", "月")
        val edits = emptySet<String>().editVoices(doc.lines, setOf(0, 1, 99), VocalOverride.Right)
            .editVoices(doc.lines, setOf(2), VocalOverride.Backing)
            .editVoices(doc.lines, setOf(3), VocalOverride.Both)
        val edited = doc.applyVoiceEdits(edits)
        assertEquals(listOf(Flipped, Flipped, Normal, Center), edited.lines.map { it.agent?.alignment })
        assertEquals("local:bg", edited.lines[2].agent?.id)
        assertNull(song("different").applyVoiceEdits(edits).lines.first().agent)
        assertEquals(doc, doc.applyVoiceEdits(edits.editVoices(doc.lines, doc.lines.indices.toSet(), VocalOverride.Auto)))
    }
}
