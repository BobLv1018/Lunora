package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.account.InMemorySharedPreferences
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricsDocument
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** The real SQLite implementation is exercised separately on Android. */
internal class MemoryTrackTable : LocalTrackTable {
    var token: String? = null
    var changesWritten = mutableListOf<Int>()
    var failSlot = -1
    private var blocks = emptyList<ByteArray>()
    override fun read(token: String, accept: (ByteArray) -> Unit) {
        check(token == this.token)
        blocks.forEach(accept)
    }
    override fun update(token: String, oldSize: Int?, size: Int, changes: ((Int, ByteArray) -> Unit) -> Unit) {
        if (oldSize != null) check(oldSize == blocks.size && this.token == token)
        val temp = MutableList(size) { if (oldSize == null) null else blocks.getOrNull(it) }
        changesWritten = mutableListOf()
        changes { slot, value ->
            if (slot == failSlot) throw IOException("simulated interruption")
            changesWritten.add(slot)
            temp[slot] = value
        }
        blocks = temp.map { requireNotNull(it) }
        this.token = token
    }
}

class LocalTrackTableTest {
    private val rows = List(650) { i ->
        LocalTrackRecord("f$i", "content://local/$i", "wave$i.flac", "歌 $i [ , ] } \" ∆ \n é 🎶",
            "Artist", "Album", 218000, "audio/flac", 41000L, 128)
    }

    @Test fun readLegacyWithoutWritingThenMigrateOnActualChangeAndWriteJustOneSlotAfterwards() {
        val prefs = InMemorySharedPreferences()
        LocalMusicRepository(prefs).replaceTracks(rows)
        val old = prefs.getString("tracks", null)
        val table = MemoryTrackTable()
        val repo = LocalMusicRepository(prefs, table)
        // Evict the shared index to force reading the serialized legacy document.
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(rows, repo.tracks())
        assertNull(table.token)
        repo.setFavorite("f0", false)
        assertSame(old, prefs.getString("tracks", null))
        repo.setFavorite("f0", true)
        assertEquals(650, table.changesWritten.size)
        val token = table.token
        assertNotNull(token)
        assertEquals(token, prefs.getString("tracks", null))
        val before = repo.tracks()
        LocalMusicRepository(prefs, table).setFavorite("f274", true)
        assertEquals(listOf(274), table.changesWritten)
        assertFalse(before[274].isFavorite)
        assertEquals(token, table.token)
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(listOf("f0", "f274"), repo.tracks().filter { it.isFavorite }.map { it.fileKey })
        assertEquals(rows.last(), repo.tracks().last())
    }

    /** Android commits can change the in-memory map and still return false. */
    private class Unwritable(private val impl: android.content.SharedPreferences) :
        android.content.SharedPreferences by impl {
        override fun edit(): android.content.SharedPreferences.Editor {
            val edit = impl.edit()
            return object : android.content.SharedPreferences.Editor by edit {
                override fun putString(key: String?, value: String?): android.content.SharedPreferences.Editor {
                    edit.putString(key, value)
                    return this
                }
                override fun commit(): Boolean {
                    edit.commit()
                    return false
                }
            }
        }
    }

    @Test fun failedPointerCommitPreservesLegacySnapshotAndCanRetry() {
        val backing = InMemorySharedPreferences()
        LocalMusicRepository(backing).replaceTracks(rows.take(3))
        val legacy = backing.getString("tracks", null)
        val table = MemoryTrackTable()
        val repo = LocalMusicRepository(Unwritable(backing), table)
        assertThrows(IOException::class.java) { repo.replaceTracks(rows) }
        assertSame(legacy, backing.getString("tracks", null))
        assertEquals(rows.take(3), repo.tracks())
        val live = LocalMusicRepository(backing, table)
        live.replaceTracks(rows)
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(rows, live.tracks())
    }

    @Test fun failureToPersistSmallLibraryEditDoesNotReportNewMetadata() {
        val backing = InMemorySharedPreferences()
        val repo = LocalMusicRepository(Unwritable(backing), MemoryTrackTable())
        repo.replaceTracks(rows.take(1))
        val old = rows.first()
        val version = LocalMusicRepository.changes.value
        val payload = LocalMetadataPayload("Changed", "Band", "Album")
        assertThrows(IOException::class.java) {
            repo.applyEdit(old, payload, null, null, false, null, old.sizeBytes, old.lastModifiedMs)
        }
        assertEquals(version, LocalMusicRepository.changes.value)
        assertEquals(old, repo.track(old.fileKey))
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(old, LocalMusicRepository(backing).track(old.fileKey))
    }

    @Test fun failedInitialImportAndRescanDoNotPublishPartialRows() {
        val prefs = InMemorySharedPreferences()
        val table = MemoryTrackTable()
        val repo = LocalMusicRepository(prefs, table)
        repo.replaceTracks(rows.take(3))
        val prior = prefs.getString("tracks", null)
        assertTrue(prior!!.startsWith("["))
        table.failSlot = 42
        assertThrows(IOException::class.java) { repo.replaceTracks(rows) }
        assertEquals(prior, prefs.getString("tracks", null))
        assertEquals(rows.take(3), repo.tracks())
        table.failSlot = -1
        repo.replaceTracks(rows)
        val revision = LocalMusicRepository.changes.value
        table.failSlot = 75
        assertThrows(IOException::class.java) { repo.replaceTracks(rows.reversed()) }
        assertEquals(revision, LocalMusicRepository.changes.value)
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(rows, repo.tracks())
        table.failSlot = -1
        repo.replaceTracks(rows.take(4))
        assertTrue(table.changesWritten.isEmpty())
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(rows.take(4), repo.tracks())
        repo.replaceTracks(emptyList())
        assertTrue(repo.tracks().isEmpty())
        repo.replaceTracks(rows.take(5))
        assertEquals((0..4).toList(), table.changesWritten)
        assertEquals(rows.take(5), repo.tracks())
    }

    @Test fun smallLibraryWithLargeLyricsCanPromoteAndKeepArtworkAndEdits() {
        val prefs = InMemorySharedPreferences()
        val table = MemoryTrackTable()
        val repo = LocalMusicRepository(prefs, table)
        repo.replaceTracks(rows.take(2))
        assertNull(table.token)
        val line = LyricLine(1000, 5000, "🌅波".repeat(88_000))
        val words = LyricsDocument(listOf(line), autoSyncModelKey = "zh", recognitionFallback = true)
        assertTrue(repo.updateLyrics(rows[1], words))
        assertNotNull(table.token)
        assertTrue(repo.updateArtwork(listOf(rows.first() to "content://private/album")))
        assertEquals(listOf(0), table.changesWritten)
        LocalMusicRepository(InMemorySharedPreferences()).tracks()
        assertEquals(words, repo.track("f1")!!.cachedLyrics)
        assertEquals("content://private/album", repo.track("f0")!!.artworkUri)
    }
}
