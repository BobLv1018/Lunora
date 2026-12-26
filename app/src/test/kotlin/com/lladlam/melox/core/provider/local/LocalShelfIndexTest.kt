package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.account.InMemorySharedPreferences
import org.junit.Assert.*
import org.junit.Test

class LocalShelfIndexTest {
    private val first = LocalTrackRecord(
        fileKey = "a", contentUri = "content://local/a", displayName = "a.flac",
        title = "Morning", artist = "Echo", album = "One", durationMs = 1000, mimeType = "audio/flac",
        sizeBytes = 3120, lastModifiedMs = 5000, folderKey = "a1", folderName = "Live",
    )
    private val second = first.copy(fileKey = "b", contentUri = "content://local/b", artist = "Tide", folderKey = "b1")

    @Test fun visiblePlaylistPagesFollowBothSnapshotsWithoutMovingEditedGroups() {
        val prefs = InMemorySharedPreferences()
        val db = LocalMusicRepository(prefs)
        db.replaceTracks(listOf(first, second))
        val initial = LocalPlaylist("a", "First", listOf("deleted", "a", "b"))
        val another = LocalPlaylist("b", "Second", listOf("a"))
        db.savePlaylist(initial)
        db.savePlaylist(another)
        val rows = db.playlistRecords("a")
        assertSame(rows, LocalMusicRepository(prefs).playlistRecords("a"))
        assertEquals(listOf(first,second), rows)
        val version = LocalLibraryRevision.revision.value
        db.savePlaylist(initial)
        assertEquals(version, LocalLibraryRevision.revision.value)
        db.savePlaylist(initial.copy(trackKeys = listOf("b","a")))
        assertEquals(listOf("a", "b"), db.playlists().map { it.id })
        assertEquals(listOf(second,first), db.playlistRecords("a"))
        db.replaceTracks(listOf(first))
        assertEquals(listOf(first), db.playlistRecords("a"))
        db.removePlaylist("a")
        assertTrue(db.playlistRecords("a").isEmpty())
        assertEquals(listOf(another), db.playlists())
    }

    @Test fun equalFolderNamesOnDifferentVolumesDoNotMergeOrStoreAnAbsolutePath() {
        val prefs = InMemorySharedPreferences()
        val db = LocalMusicRepository(prefs)
        db.replaceTracks(listOf(first,second,second.copy(fileKey = "old", folderKey = null, folderName = null)))
        val before = db.folderPlaylists()
        assertEquals(3, before.size)
        assertEquals(listOf("Live", "Live", "本地音乐文件夹"), before.map { it.name })
        assertEquals(3, before.map { it.id }.toSet().size)
        assertSame(before, db.folderPlaylists())
        // Force a real JSON read instead of hitting the per-process soft index.
        LocalMusicRepository(InMemorySharedPreferences()).replaceTracks(listOf(second))
        assertEquals(before, LocalMusicRepository(prefs).folderPlaylists())
        db.replaceTracks(listOf(second, first))
        assertEquals(before.first().id, db.folderPlaylists().last().id)
        assertEquals(listOf("b"),db.folderPlaylists().first().trackKeys)
    }

    @Test fun anEditedRecordCanMoveToAnotherScannedFolderWithoutLosingTheEdit() {
        val db = LocalMusicRepository(InMemorySharedPreferences())
        val edited = first.copy(title = "Edited", editRevision = 2)
        db.replaceTracks(listOf(edited))
        val old = db.folderPlaylists()
        db.replaceTracks(listOf(first.copy(folderName="Acoustic",folderKey="new")))
        assertNotSame(old, db.folderPlaylists())
        assertEquals("Acoustic", db.folderPlaylists().single().name)
        assertEquals("Edited", db.track(first.fileKey)!!.title)
    }

    @Test fun compilationArtistCombinesAnAlbumWithoutMergingSongArtists() {
        val db = LocalMusicRepository(InMemorySharedPreferences())
        db.replaceTracks(listOf(first,second).map { it.copy(albumArtist = "Various") })
        val albums = db.albums()
        assertSame(albums,db.albums())
        assertSame(db.artists(),db.artists())
        assertEquals(2,albums.single().records.size)
        assertEquals(2,db.artists().size)
        db.replaceTracks(listOf(first, second).map { it.copy(sizeBytes = 3600) })
        assertNotSame(albums, db.albums())
        assertEquals(2,db.albums().size)
    }

    @Test fun searchFindsRecognizedAndOriginalMetadataIncludingMixedCase() {
        val song = first.copy(recognizedTitle = "In the Hills", recognizedAlbum = "Four",
            recognizedArtist = "溪流", albumArtist = "群星")
        for (query in listOf("morning","echo","OnE","溪","hIlls","FLAC","群星","four")) {
            assertTrue(query, song.matchesSearch(query))
        }
        assertFalse(song.matchesSearch("missing"))
    }

    @Test fun pagingOnlyMaterializesTheRequestedWindow() {
        var reads = 0
        val range = object : AbstractList<Int>() {
            override val size = 100_007
            override fun get(index: Int): Int { reads++; return index }
        }
        val first = mappedLocalPage(range, 3, 100) { it * 10 }
        assertEquals(100, reads)
        assertEquals(2000, first.items.first())
        assertEquals(2990, first.items.last())
        assertTrue(first.hasMore)
        val last = mappedLocalPage(range, 1001, 100) { it }
        assertEquals(107, reads)
        assertEquals(7,last.items.size)
        assertFalse(last.hasMore)
        assertTrue(localPage(range,Int.MAX_VALUE,Int.MAX_VALUE).items.isEmpty())
        assertEquals(107, reads)
    }

    @Test fun indexingRetainsExistingFileIdentifiers() {
        for (name in listOf("content://media/external/audio/media/229", "content://volume/云/音轨 1")) {
            val oldKey = java.security.MessageDigest.getInstance("SHA-256")
                .digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
            assertEquals(oldKey,localFileKey(name))
            assertEquals(oldKey.take(40),localIndexDigest(name))
        }
    }
}
