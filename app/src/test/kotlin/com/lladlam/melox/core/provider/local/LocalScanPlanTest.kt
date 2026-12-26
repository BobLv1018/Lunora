package com.lladlam.melox.core.provider.local

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LocalScanPlanTest {
    private fun row(id: String, root: String? = null) =
        LocalTrackRecord(id, "content://test/$id", "$id.flac", id, "A", "B", 120000, "audio/flac",
            1000L, 10L, sourceRootUri = root)

    @Test fun boundedAndOrderedForLargeLibraries() = runBlocking {
        val jobs = mutableSetOf<Job>()
        val values = List(10000) { it }
        val result = values.scanMap(2) {
            jobs.add(currentCoroutineContext().job)
            if (it % 13 == 0) yield()
            it.takeIf { i -> i % 7 != 0 }
        }
        assertEquals(values.filter { it % 7 != 0 }, result)
        assertEquals(2, jobs.size)
    }

    @Test fun noNewWorkAfterCancellation() = runBlocking {
        var started = 0
        val ready = CompletableDeferred<Unit>()
        val job = launch {
            List(1000) { it }.scanMap(3) {
                if (++started == 3) ready.complete(Unit)
                awaitCancellation()
            }
        }
        ready.await()
        job.cancelAndJoin()
        assertEquals(3, started)
    }

    @Test fun unreadableRootsPreservedAndEmptyOnesAreRemoved() {
        val a = row("A")
        val b = row("B","tree")
        val c = row("C","empty")
        val scans = listOf(ScannedSource(null, null), ScannedSource("tree",listOf(b,b)), ScannedSource("empty",emptyList()))
        assertEquals(listOf(b,a), mergeScannedSources(listOf(a,b,c), scans))
    }

    @Test fun staleProviderDoesNotDiscardConcurrentUserEdits() {
        val rows = listOf(row("A"), row("B"), row("C"))
        val edited = rows.take(2).map { it.copy(editRevision = 1, title = "edited", sizeBytes = 2000L) }
        val current = edited + rows.last()
        assertEquals(edited, mergeScannedSources(current, listOf(ScannedSource(null, rows.take(1))), rows))
        assertEquals(emptyList<LocalTrackRecord>(), mergeScannedSources(current, listOf(ScannedSource(null, emptyList())), current))
    }
}
