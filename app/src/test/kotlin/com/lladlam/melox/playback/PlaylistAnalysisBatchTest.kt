package com.lladlam.melox.playback

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class PlaylistAnalysisBatchTest {
    @Test fun aNewBatchCannotInheritSuccessOrContinueAfterCancellation() {
        val first = PlaylistAnalysisBatch()
        first.start(14, 14, 1)
        assertFalse(first.progress.value.running)
        assertEquals(14, first.progress.value.completed)
        val second = PlaylistAnalysisBatch()
        assertEquals(0, second.progress.value.completed)
        assertEquals(0, second.progress.value.total)
        second.start(20, 2, 3)
        second.advance(true, 12L)
        second.stop()
        assertFalse(second.advance(false, 40_000))
        assertEquals(MeloXAudioAnalysisProgress(false, 3, 20, 1), second.progress.value)
        assertEquals(14, first.progress.value.completed)
    }

    @Test fun notificationsAreBoundedEvenWhenAllItemsReturnAtOnce() {
        val batch = PlaylistAnalysisBatch()
        batch.start(100_000, 0, 0)
        var updates = 0
        repeat(100_000) { i ->
            if (batch.advance(i % 10 == 0, i / 10L)) updates++
        }
        assertEquals(9, updates)
        assertEquals(MeloXAudioAnalysisProgress(false, 100_000, 100_000, 10_000), batch.progress.value)
        assertFalse(batch.advance(true, 40_000))
        batch.start(1, 0, 50_000)
        assertFalse(batch.advance(false, 80_000))
        assertFalse(batch.progress.value.running)
    }

    @Test fun twoJobsProcessEveryTrackExactlyOnce() = runBlocking {
        val workers = mutableSetOf<Job>()
        val seen = IntArray(30_000)
        processAnalysisBatch(seen.indices.toList()) { index ->
            workers.add(checkNotNull(currentCoroutineContext()[Job]))
            if (index % 32 == 0) yield()
            seen[index]++
        }
        assertEquals(2, workers.size)
        assertTrue(seen.all { it == 1 })
        processAnalysisBatch(emptyList<Int>()) { fail("empty batch started a worker") }
    }

    @Test fun workerCancellationNeverReportsSuccess() = runBlocking {
        val started = AtomicInteger()
        val error = runCatching {
            processAnalysisBatch((1..10_000).toList()) {
                if (started.incrementAndGet() == 4) throw CancellationException("sample cancelled")
                yield()
            }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertTrue(started.get() < 20)
    }
}
