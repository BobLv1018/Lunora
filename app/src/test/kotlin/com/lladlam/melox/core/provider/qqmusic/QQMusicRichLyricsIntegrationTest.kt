package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.ui.player.closestLyricRecording
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class QQMusicRichLyricsIntegrationTest {
    // Anonymous public metadata only. No user session, streaming URLs or audio.
    private fun liveOnly() = assumeTrue("Enable LUNORA_LIVE_CATALOG=1 to query public catalogs",
        System.getenv("LUNORA_LIVE_CATALOG") == "1")

    @Test
    fun fetchesTeyvatBalladFromLiveQqMusic() = runBlocking {
        liveOnly()
        val session = QQMusicSession("", "", "")
        val api = QQMusicCatalogClient(sessionProvider = { session })
        val track = api.searchTracks("提瓦特民谣", page = 1, pageSize = 20).items
            .firstOrNull { it.title.contains("提瓦特民谣") }
            ?: error("QQ音乐搜索未返回提瓦特民谣")
        val document = QQMusicRichLyricsClient(sessionProvider = { session }).lyrics(track)

        println("TRACK=${track.title} / ${track.artistText}")
        println("LINES=${document.lines.size}, WORD_SYNC=${document.lines.count { it.syllables.isNotEmpty() }}")
        println("TRANSLATED=${document.lines.count { !it.translation.isNullOrBlank() }}")
        println("ROMANIZED=${document.lines.count { !it.romanization.isNullOrBlank() }}")
        assertTrue(document.lines.isNotEmpty())
        assertTrue(document.lines.any { it.syllables.isNotEmpty() })
    }
    @Test
    fun aMultiSingerTitleUsesTheRightRecordingAndReturnsTimedLines() = runBlocking {
        liveOnly()
        val session = QQMusicSession("", "", "")
        val api = QQMusicCatalogClient(sessionProvider = { session })
        val title = "献给风和蝉鸣"
        val artists = "WOVOP/洛天依/乐正绫"
        val duration = 159_941L
        val candidates = api.searchTracks(title, page = 1, pageSize = 10).items.filter {
            com.lladlam.melox.ui.player.isSafeCrossProviderLyricMatch(title, artists, duration, it)
        }
        val track = requireNotNull(candidates.closestLyricRecording(artists, duration))
        val doc = QQMusicRichLyricsClient(sessionProvider = { session }).lyrics(track)
        println("QQ duration=${track.durationMs}ms, timed=${doc.lines.count { it.syllables.isNotEmpty() }}")
        assertTrue(doc.lines.any { it.syllables.isNotEmpty() && it.timeMs > 0 })
        assertTrue(doc.lines.all { it.timeMs in 0..(duration + 2500) })
    }

    @Test
    fun neteaseSearchAndTimestampedTranslations() = runBlocking {
        liveOnly()
        val api = com.lladlam.melox.core.network.NeteaseSearchClient()
        val track = api.searchSongs("Rubia", limit = 10)
            .first { it.name.contains("Rubia", ignoreCase = true) && it.artists.contains("周深") }
        val doc = api.lyrics(track.id)
        println("Netease duration=${track.durationMs}ms, timed=${doc.lines.count { it.syllables.isNotEmpty() }}")
        assertTrue(doc.lines.any { it.syllables.isNotEmpty() && !it.translation.isNullOrBlank() })
        assertTrue(doc.lines.all { it.timeMs in 0..(track.durationMs + 2500) })
    }
}
