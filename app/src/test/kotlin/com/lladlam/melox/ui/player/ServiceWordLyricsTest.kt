package com.lladlam.melox.ui.player

import com.lladlam.melox.core.lyrics.*
import org.junit.Assert.*
import org.junit.Test

class ServiceWordLyricsTest {
    @Test fun lateResultsCannotReplaceAnUpgradeOrAnExplicitSourceSwitch() {
        val owner = LyricLoadOwner()
        val first = owner.begin()
        assertTrue(owner.acceptBase(first))
        assertTrue(owner.markUpgrade(first))
        assertFalse(owner.acceptBase(first))
        val base = LyricsDocument(listOf(LyricLine(0L, text = "A")), source = LyricSource.QQMusic)
        assertFalse(owner.acceptResult(first, base, base))
        assertTrue(owner.acceptResult(first, base, base.copy(source = LyricSource.Local, quality = LyricQuality.Authored)))
        val second = owner.begin()
        assertTrue(owner.acceptResult(second, base, base))
        assertFalse(owner.markUpgrade(first))
        assertTrue(owner.acceptBase(second))
        owner.dispose()
        assertFalse(owner.markUpgrade(second))
        assertFalse(owner.acceptBase(second))
    }

    @Test fun qqMusicAcceptsBothResponseFieldsAndSkipsAnInvalidFirstOne() {
        val words = "[42000,1000]心(42000,500)动(42500,500)"
        val plain = "[00:42.00]心动"
        for ((qrc, lyric) in listOf(words to plain, "1" to words, "invalid" to words, "" to words)) {
            val data = org.json.JSONObject().put("qrc", qrc).put("lyric", lyric)
            val parsed = com.lladlam.melox.core.provider.qqmusic.parseQQTimedResponse(data)
            assertEquals(2, parsed.lines.single().syllables.size)
        }
    }

    @Test fun lateWordTimingSurvivesBothServices() {
        val yrc = NeteaseLyricParser.parse(
            yrc = "[42000,1500](42000,500,0)山(42500,500,-1)与(43000,500)海",
            lrc = "[00:42.00]山与海"
        )
        val qrc = QQMusicQrcLyricsParser.parse("[42000,1500]山(42000,500)与(42500,500)海(43000,500)")
        for (doc in listOf(yrc, qrc)) {
            val result = LyricTimelineProcessor.process(doc)
            assertTrue(hasWordTiming(result))
            assertEquals("山与海", result.lines.single().text)
            assertEquals(listOf(42000L, 42500L, 43000L), result.lines.single().syllables.map { it.startTimeMs })
        }
    }
    @Test fun lineOnlyDoesNotPretendToBeTimed() {
        assertFalse(hasWordTiming(NeteaseLyricParser.parse("", "[00:42.00]山与海")))
        assertFalse(hasWordTiming(QQMusicQrcLyricsParser.parse("[00:42.00]山与海")))
    }
    @Test fun quickSizeCycleMatchesSettings() {
        assertEquals(listOf(1f, 1.12f, 1.25f, .85f), listOf(.85f, 1f, 1.12f, 1.25f).map(::nextLyricSize))
    }
}
