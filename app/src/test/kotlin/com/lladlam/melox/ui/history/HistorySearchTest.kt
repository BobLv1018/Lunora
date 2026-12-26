package com.lladlam.melox.ui.history

import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.playback.HistoryEntry
import org.junit.Assert.*
import org.junit.Test

class HistorySearchTest {
    private fun entry(id: String, title: String) = HistoryEntry(
        MusicTrack(MusicResourceId(MusicSource.Local, id), title,
            listOf(MusicArtistRef(name = "夏天"), MusicArtistRef(name = "Alice")),
            MusicAlbumRef(name = "Night Sky")), 123L)
    private val first = entry("a", "月光")
    private val second = entry("b", "风")
    private val rows = listOf(first, second)

    @Test fun termsCanSpanArtistAlbumAndTitle() {
        assertEquals(listOf(second), searchHistory(rows, " SKY　风  alice 夏 "))
        assertEquals(emptyList<HistoryEntry>(), searchHistory(rows, "夏 雪"))
    }

    @Test fun preservesOrderAndAvoidsInventingMatchesForMissingMetadata() {
        assertSame(rows, searchHistory(rows, "  "))
        assertEquals(rows, searchHistory(rows, "aLIce"))
        val unknown = first.copy(track = first.track.copy(album = null, artists = emptyList()))
        assertTrue(searchHistory(listOf(unknown), "null").isEmpty())
        assertEquals(listOf(unknown), searchHistory(listOf(unknown), "月"))
    }
}
