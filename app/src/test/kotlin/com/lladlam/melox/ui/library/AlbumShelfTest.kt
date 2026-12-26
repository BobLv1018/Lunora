package com.lladlam.melox.ui.library

import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.*
import org.junit.Assert.*
import org.junit.Test

class AlbumShelfTest {
    private val cloud = MusicSource.Netease
    private val track = SearchSong(16, "歌曲", "歌手", "专辑", albumId = 25, artworkUrl = "art")

    @Test fun savedMetadataWinsAndRepeatedAlbumsCollapse() {
        val album = MusicAlbumSummary(MusicResourceId(cloud, "25"), "收藏版本")
        val songs = listOf(track, track.copy(albumId = 12), track.copy(albumId = 12))
        val result = shelfAlbums(cloud, listOf(album), songs)
        assertEquals(listOf("25", "12"), result.map { it.id.value })
        assertEquals(album, result.first())
        assertEquals("art", result.last().artworkUrl)
    }

    @Test fun noGuessedAlbumWithoutProviderIdentity() {
        assertTrue(shelfAlbums(MusicSource.Local, emptyList(), listOf(track)).isEmpty())
        assertTrue(shelfAlbums(cloud, emptyList(), listOf(track.copy(albumId = 0))).isEmpty())
    }

    @Test fun opaqueAlbumIdsStayWithTheirService() {
        val qq = MusicSource.QQMusic
        val ref = MusicAlbumRef(MusicResourceId(qq, "abc-1"), "QQ 专辑")
        val song = track.copy(providerTrack = MusicTrack(MusicResourceId(qq, "xyz"), "歌", emptyList(), ref))
        assertEquals(ref.id, shelfAlbums(qq, emptyList(), listOf(song)).single().id)
        assertTrue(shelfAlbums(cloud, emptyList(), listOf(song)).isEmpty())
    }
}
