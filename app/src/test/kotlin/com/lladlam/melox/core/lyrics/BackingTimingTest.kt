package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.provider.local.LocalLyricsCodec
import org.junit.Assert.*
import org.junit.Test

class BackingTimingTest {
    @Test fun qqLineOnlyBackingUsesItsOwnWindowWithoutChangingProviderData() {
        val raw = QQMusicQrcLyricsParser.parse(
            primary = "[1000,3000]甲(1000,900)乙(2000,900)\n[bg:1500,1000]（和声）",
        ).copy(pseudoTimingAllowed = false)
        val display = raw.withBackingDisplayTiming()
        val lead = display.lines.single()
        val backing = lead.accompaniment.single()
        assertEquals("和声", backing.text)
        assertEquals(listOf(LyricSyllable("和", 1500, 2000), LyricSyllable("声", 2000, 2500)), backing.syllables)
        assertEquals(LyricTimingKind.LineSynchronized, backing.timingKind)
        assertSame(raw.lines.single().syllables, lead.syllables)
        assertTrue(raw.lines.single().accompaniment.single().syllables.isEmpty())
        assertEquals(raw.quality, display.quality)
    }

    @Test fun neteaseKeepsAbsoluteNotesAndGapsEvenWhenVoiceOutlastsLead() {
        val raw = NeteaseLyricParser.parse(
            yrc = "[8000,1000](8000,500,0)主\n[bg:7500,1100](7500,300,0)啊(8700,1200,0)哈\n[9000,1000](9000,700,0)乙",
            lrc = "",
        )
        val display = raw.withBackingDisplayTiming()
        val vocal = display.lines.first().accompaniment.single()
        assertEquals(raw.lines.first().accompaniment.single().syllables, vocal.syllables)
        assertEquals(2400L, vocal.durationMs)
        assertTrue(vocal.precedesLead(display.lines.first()))
        assertEquals(setOf(0), LyricTimelineProcessor.activeTimedLineIndexes(display, 7600))
        assertEquals(setOf(0, 1), LyricTimelineProcessor.activeTimedLineIndexes(display, 9550))
        assertEquals(setOf(1), LyricTimelineProcessor.activeTimedLineIndexes(display, 9900))
    }

    @Test fun neteaseRelativeBackgroundWordsFollowSongClockWhenSeekingBack() {
        val display = NeteaseLyricParser.parse(
            yrc = "[10000,3000](10000,400,0)主\n[bg:11000,1500](0,300,0)和(900,600,0)声", lrc = "",
        ).withBackingDisplayTiming()
        fun wordsAt(position: Long) = LyricTimelineProcessor.eventsAt(display, position).activeEvents
            .filterIsInstance<LyricEvent.AccompanimentWordEnter>().map { it.word.text }
        assertEquals(listOf("和", "声"), wordsAt(12000))
        assertEquals(listOf("和"), wordsAt(11500))
        assertTrue(wordsAt(10999).isEmpty())
        assertEquals(11900L, LyricTimelineProcessor.nextEventTimeMs(display, 11500))
    }

    @Test fun translatedQqBackingKeepsAuthoredClock() {
        val display = QQMusicQrcLyricsParser.parse(
            primary = "[1000,3000]Here(1000,700)\n[bg:2000,2000]Sing (2000,500)on(3000,1000)",
            translation = "[1000,3000]这里(1000,700)\n[bg:2000,2000]再(2000,1400)唱(3400,600)",
        ).withBackingDisplayTiming()
        val voice = display.lines.single().accompaniment.single().asDisplayLine()
        val translation = voice.timedTranslation(forBacking = true)!!
        assertEquals("再唱", translation.text)
        assertEquals(3400L, translation.syllables.last().startTimeMs)
        assertEquals(LyricTimingKind.Precise, translation.timingKind)
    }

    @Test fun translatedBackingSkipsThePauseBetweenNotes() {
        val voice = LyricAccompaniment(400, 1200, "和声",
            listOf(LyricSyllable("和", 400, 800), LyricSyllable("声", 1200, 1600)),
            translation = "（回音）").asDisplayLine()
        val translated = voice.timedTranslation(forBacking = true)!!
        assertEquals(listOf(LyricSyllable("回", 400, 800), LyricSyllable("音", 1200, 1600)), translated.syllables)
        assertNull(voice.timedTranslation())
    }

    @Test fun missingDurationStopsAtNextBackingOrLeadEnd() {
        val raw = LyricsDocument(listOf(LyricLine(200, 2600, "领唱", accompaniment = listOf(
            LyricAccompaniment(1000, text = "呀呀"), LyricAccompaniment(1300, text = "呀啊"),
        ))))
        val (first, second) = raw.withBackingDisplayTiming().lines.single().accompaniment
        assertEquals(1300L, first.syllables.last().endTimeMs)
        assertEquals(2800L, second.syllables.last().endTimeMs)
    }

    @Test fun shortBracketEchoAndManualBackingWorkWithoutMainWordTiming() {
        val raw = LyricsDocument(listOf(
            LyricLine(0, 1800, "主唱"), LyricLine(1550, 200, "（啊呀）"),
            LyricLine(2000, 1200, "回应"),
        ))
        val arranged = raw.arrangeVocals("", "", null, true, false)
        val saved = emptySet<String>().editVoices(arranged.lines, setOf(1), VocalOverride.Backing)
        val display = arranged.applyVoiceEdits(saved).withBackingDisplayTiming()
        assertTrue(display.lines.first().syllables.isEmpty())
        assertEquals(listOf(1650L, 1750L), display.lines.first().accompaniment.single().syllables.map { it.endTimeMs })
        assertEquals(listOf(2000L, 2600L), display.lines.last().syllables.map { it.startTimeMs })
    }

    @Test fun relativeOffsetsStayRelativeWhenTheSongStartsWithBacking() {
        val qq = QQMusicQrcLyricsParser.parse(
            primary = "[100,2500]主(100,1000)\n[bg:400,2000]啊(0,300)呀(800,1200)",
        )
        val netease = NeteaseLyricParser.parse(
            yrc = "[100,2500](100,1000,0)主\n[bg:400,2000](0,300,0)啊(800,1200,0)呀", lrc = "",
        )
        for (source in listOf(qq, netease)) {
            val words = source.withBackingDisplayTiming().lines.single().accompaniment.single().syllables
            assertEquals(listOf(LyricSyllable("啊", 400, 700), LyricSyllable("呀", 1200, 2400)), words)
        }
    }

    @Test fun localCacheRestoresTranslatedVoiceAndAcceptsOldRecords() {
        val original = NeteaseLyricParser.parse(
            yrc = "[2000,3000](2000,2000,0)A\n[bg:2700,1500](2700,600,0)La(3300,900,0)La",
            translatedYrc = "[2000,3000](2000,2000,0)甲\n[bg:2700,1500](2700,300,0)啦(3000,1200,0)啦",
            lrc = "",
        )
        val json = LocalLyricsCodec.encodeLyrics(original)
        val reloaded = LocalLyricsCodec.decodeLyrics(json)
        assertEquals(original, reloaded)
        val voice = reloaded.lines.single().accompaniment.single()
        assertEquals(3000L, voice.translationSyllables.last().startTimeMs)
        json.getJSONArray("lines").getJSONObject(0).getJSONArray("accompaniment").getJSONObject(0)
            .remove("translationSyllables")
        val old = LocalLyricsCodec.decodeLyrics(json).withBackingDisplayTiming()
        val line = old.lines.single().accompaniment.single().asDisplayLine()
        assertTrue(line.translationSyllables.isEmpty())
        assertEquals("啦啦", line.timedTranslation(forBacking = true)!!.text)
    }

    @Test fun unsyncedAndSoloTracksRemainUntouched() {
        val solo = LyricsDocument(listOf(LyricLine(0, text = "主唱")))
        val plain = LyricsDocument(listOf(LyricLine(0, text = "主唱",
            accompaniment = listOf(LyricAccompaniment(0, text = "伴唱")))), isUnsynchronized = true)
        assertSame(solo, solo.withBackingDisplayTiming())
        assertSame(plain, plain.withBackingDisplayTiming())
    }
}
