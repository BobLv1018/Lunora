package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.lyrics.LyricFileParser
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LocalClockCacheTest {
    private val song = LocalTrackRecord("id", "content://media/1", "radio.mp3", "R", "A", "", 21000, null, 17, 10)
    private val source = LocalRecordingLyrics(LyricFileParser.parse("[00:03.00]今日"), "id", 10, 17)

    @Test fun sharedReadsInvalidateAfterEditsTimeoutOrMemoryPressure() = runBlocking {
        var now = 10L
        var reads = 0
        val reader = LocalClockCache(this) { now }
        suspend fun load(record: LocalTrackRecord = song, epoch: Long = 1L) = reader.read(record, epoch) {
            reads++
            yield()
            source
        }
        List(60) { async { load() } }.awaitAll().forEach { assertSame(source, it) }
        assertEquals(1, reads)
        assertNull(load(song.copy(lyricsEdited = true)))
        assertEquals(1, reads)
        load(song.copy(sizeBytes = 110))
        load(epoch = 2)
        assertEquals(3, reads)
        now += 30_001
        load(epoch = 2)
        reader.trim()
        load(epoch = 2)
        assertEquals(5, reads)
    }

    @Test fun anEarlierRecordingMayFinishLateWithoutOverwritingNewRevision() = runBlocking {
        val reader = LocalClockCache(this)
        val wait = CompletableDeferred<Unit>()
        val pending = async { reader.read(song, 0) { wait.await(); source } }
        yield()
        assertNull(reader.read(song, 1) { null })
        wait.complete(Unit)
        assertSame(source, pending.await())
        assertNull(reader.read(song, 1) { error("Late read discarded the newer clock") })
    }

    @Test fun memoryTrimDoesNotResurrectDeferredResultsOrInterruptWaiters() = runBlocking {
        val cache = LocalClockCache(this)
        val subscribed = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val old = async { cache.read(song, 0) { subscribed.complete(Unit); release.await(); source } }
        subscribed.await()
        cache.trim()
        release.complete(Unit)
        assertSame(source, old.await())
        assertNull(cache.read(song, 0) { null })
    }
}
