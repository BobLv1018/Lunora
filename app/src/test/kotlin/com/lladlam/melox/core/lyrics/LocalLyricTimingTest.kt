package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.bilibili.lyricOffsetKey
import com.lladlam.melox.core.provider.local.EmbeddedLyrics
import com.lladlam.melox.ui.player.acceptLoadedLyrics
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

class LocalLyricTimingTest {
    private val lrc = """
        [00:10.80]春风
        [00:13.62]夏夜
        [00:16.44]秋天
        [00:19.23]冬雪
        [02:29.10]春风
    """.trimIndent()
    private val local = LyricFileParser.parse(lrc)
    private val cues = listOf(10800L, 13620L, 16440L, 19230L, 149100L)

    private fun words(start: Long, text: String) = LyricLine(
        timeMs = start, text = text,
        syllables = text.mapIndexed { i, char ->
            LyricSyllable(char.toString(), start + i * 1550, start + (i + 1) * 1550)
        },
    )

    private fun online() = LyricsDocument(
        lines = listOf(words(11170, "春风"), words(14700, "夏夜"), words(19270, "冬雪")),
        source = LyricSource.QQMusic,
    )

    @Test fun missingDuetLinesAndRepeatedVersesKeepTheirFileTimes() {
        val enriched = local.withLocalWordTiming(online())
        assertEquals(cues, enriched.lines.map { it.timeMs })
        assertEquals(local.lines.map { it.text }, enriched.lines.map { it.text })
        assertEquals(listOf(2, 2, 0, 2, 0), enriched.lines.map { it.syllables.size })
        assertEquals(10800L, enriched.lines.first().syllables.first().startTimeMs)
        assertEquals(13620L, enriched.lines.first().syllables.last().endTimeMs)
        assertEquals(16440L, enriched.lines[1].syllables.last().endTimeMs)
        assertEquals(1, enriched.highlightedIndex(16439L, LyricHighlightStrategy.FirstSyllableOrLineStart))
        assertEquals(2, enriched.highlightedIndex(16440L, LyricHighlightStrategy.FirstSyllableOrLineStart))
        assertSame(enriched, enriched.withLocalWordTiming(online()))
        assertFalse(acceptLoadedLyrics(enriched, local))
        assertTrue(acceptLoadedLyrics(online(), local))
    }

    @Test fun mismatchedWordsAndDistantTimestampsNeverMoveTheClock() {
        val wrong = online().copy(lines = listOf(words(11170, "春风"), words(14700, "其它"), words(26000, "冬雪")))
        assertSame(local, local.withLocalWordTiming(wrong))
        assertSame(local, local.withLocalWordTiming(LyricsDocument(emptyList())))
    }

    @Test fun differentLengthEditsCannotShareABinding() {
        assertTrue(localLyricDurationMatches(159974L, 159941L))
        assertFalse(localLyricDurationMatches(176832L, 159974L))
        assertFalse(localLyricDurationMatches(159941L, 176832L))
        assertFalse(localLyricDurationMatches(159974L, null))
        assertFalse(localLyricDurationMatches(159974L, 0L))
    }

    @Test fun differentFilesAndVideosKeepIndependentSliderKeys() {
        val first = MusicResourceId(MusicSource.Local, "media:18441")
        val second = MusicResourceId(MusicSource.Local, "media:55217")
        val video = MusicResourceId(MusicSource.Bilibili, "media:18441")
        assertNotNull(first.lyricOffsetKey())
        assertNotEquals(first.lyricOffsetKey(), second.lyricOffsetKey())
        assertNotEquals(first.lyricOffsetKey(), video.lyricOffsetKey())
        assertEquals(video.value, video.lyricOffsetKey())
        assertNull(MusicResourceId(MusicSource.QQMusic, "55217").lyricOffsetKey())
    }

    @Test fun positiveOffsetPlaysEarlierAndNegativeLaterAndIsAppliedExactlyOnce() {
        val earlier = LyricFileParser.parse("[00:00.10]开场\n$lrc\n[offset:+310]")
        assertEquals(0L, earlier.lines.first().timeMs)
        assertEquals(10490L, earlier.lines[1].timeMs)
        val later = LyricFileParser.parse("[OFFSET: -210]\n$lrc")
        assertEquals(11010L, later.lines.first().timeMs)
        assertEquals(later.lines, LyricFileParser.parse(later.editableLyrics()).lines)
        assertEquals(16439L, LyricFileParser.parse("[00:16.439]尾音").lines.single().timeMs)
    }

    @Test fun editingTextRetainsMillisecondTimesAndUntouchedEditsKeepRichFields() {
        val rich = local.withLocalWordTiming(online())
        val draft = rich.editableLyrics()
        assertTrue(draft.startsWith("[00:10.800]"))
        assertSame(rich, editedLyrics(draft, rich))
        val changed = editedLyrics(draft.replace("夏夜", "夏日"), rich)!!
        assertEquals(cues, changed.lines.map { it.timeMs })
        assertEquals("夏日", changed.lines[1].text)
        val plain = LyricFileParser.parse("没有时间戳\n也可编辑")
        assertFalse(plain.hasLocalClock())
        assertEquals("没有时间戳\n也可编辑", plain.editableLyrics())
    }

    @Test fun editOneLineRetainsOtherPartsOfTheSong() {
        val words = listOf(LyricSyllable("风", 10900, 11060))
        val lead = local.lines.first().copy(translation = "Wind", syllables = words, translationSyllables = words,
            romanizationSyllables = words, timingKind = LyricTimingKind.Precise,
            accompaniment = listOf(LyricAccompaniment(10000, 400L, "风", words)))
        val rich = local.copy(lines = listOf(lead) + local.lines.drop(1))
        val changed = editedLyrics(rich.editableLyrics()
            .replaceFirst("10.800", "11.180").replace("夏夜", "夏日"), rich)!!
        val first = changed.lines.first()
        assertEquals(11180L, first.timeMs)
        assertEquals("Wind", first.translation)
        assertEquals(11280L, first.syllables.single().startTimeMs)
        assertEquals(11440L, first.translationSyllables.single().endTimeMs)
        assertEquals(first.syllables, first.romanizationSyllables)
        assertEquals(10380L, first.accompaniment.single().timeMs)
        assertEquals("夏日", changed.lines[1].text)
        assertTrue(changed.lines.last().syllables.isEmpty())
        assertEquals(149100L, changed.lines.last().timeMs)
    }

    @Test fun repeatedTextDoesNotCloneTheEarlierSingAlongParts() {
        val rich = local.withLocalWordTiming(online())
        val duplicated = editedLyrics(rich.editableLyrics() + "\n[03:11.200]春风", rich)!!
        assertEquals(2, duplicated.lines.first().syllables.size)
        assertTrue(duplicated.lines.last().syllables.isEmpty())
        val ambiguous = editedLyrics("[00:24.100]春风", rich)!!
        assertTrue(ambiguous.lines.single().syllables.isEmpty())
    }

    private fun bytes(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().let {
        DataOutputStream(it).use(write)
        it.toByteArray()
    }

    private fun DataOutputStream.syncSafe(value: Int) {
        for (bit in 21 downTo 0 step 7) writeByte((value shr bit) and 127)
    }

    private fun tag(version: Int, content: ByteArray): ByteArray = bytes {
        val frames = bytes {
            writeBytes("APIC")
            if (version == 4) syncSafe(16385) else writeInt(16385)
            writeShort(0)
            write(ByteArray(16385))
            writeBytes("USLT")
            if (version == 4) syncSafe(content.size) else writeInt(content.size)
            writeShort(0)
            write(content)
        }
        writeBytes("ID3")
        writeByte(version)
        writeShort(0)
        syncSafe(frames.size)
        write(frames)
    }

    @Test fun mp3v24SkipsAlbumArtAndReadsChineseLyrics() {
        val data = tag(4, byteArrayOf(3) + "chi\u0000[ti:歌名]\n[ar:歌手]\n$lrc".toByteArray())
        val document = EmbeddedLyrics.read(data.inputStream())!!
        assertEquals(cues, document.lines.map { it.timeMs })
        assertEquals("春风", document.lines.first().text)
        assertEquals(LyricSource.Local, document.source)
        assertNull(EmbeddedLyrics.read(data.copyOf(data.size - 1).inputStream()))
    }

    @Test fun mp3v23HandlesBothUtf16FieldsAndLegacyUndescribedTags() {
        val lang = byteArrayOf(1) + "XXX".toByteArray()
        val bom = byteArrayOf(-1, -2)
        val body = bom + lrc.toByteArray(Charsets.UTF_16LE)
        for (description in listOf(byteArrayOf(), bom + byteArrayOf(0, 0))) {
            val document = EmbeddedLyrics.read(tag(3, lang + description + body).inputStream())!!
            assertEquals(cues, document.lines.map { it.timeMs })
            assertEquals("冬雪", document.lines[3].text)
        }
    }

    @Test fun flacReadsVorbisCommentsAndIgnoresMalformedLength() {
        val comments = bytes {
            writeInt(0)
            writeInt(Integer.reverseBytes(2))
            for (s in listOf("TITLE=作品", "lyrics=$lrc")) {
                val data = s.toByteArray()
                writeInt(Integer.reverseBytes(data.size))
                write(data)
            }
        }
        val file = bytes {
            writeBytes("fLaC")
            writeInt(34)
            write(ByteArray(34))
            writeInt(0x84000000.toInt() or comments.size)
            write(comments)
        }
        assertEquals(cues, EmbeddedLyrics.read(file.inputStream())!!.lines.map { it.timeMs })
        assertNull(EmbeddedLyrics.read(file.copyOf(49).inputStream()))
        assertNull(EmbeddedLyrics.read(byteArrayOf(73,68,51,4,0,0,127,127,127,127).inputStream()))
    }
}
