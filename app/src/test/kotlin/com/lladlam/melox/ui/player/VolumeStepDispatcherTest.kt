package com.lladlam.melox.ui.player

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class VolumeStepDispatcherTest {
    @Test fun roundsToClosestStepAndRejectsInvalidRanges() {
        assertEquals(0, volumeStep(-.1f, 15))
        assertEquals(8, volumeStep(.5f, 15))
        assertEquals(15, volumeStep(.999f, 15))
        assertEquals(150, volumeStep(1.1f, 150))
        assertNull(volumeStep(Float.NaN, 22))
        assertNull(volumeStep(.8f, 0))
        for (count in 1..240) for (i in 0..count) assertEquals(i, volumeStep(i.toFloat() / count, count))
    }

    @Test fun rapidRequestsCommitOnlyLatestStepEvenAfterFailure() = runBlocking {
        val queue = VolumeStepDispatcher(this)
        val recorded = arrayListOf<Int>()
        repeat(800) { i -> queue.offer { recorded.add(i) } }
        assertTrue(queue.running)
        yield()
        assertEquals(listOf(799), recorded)
        queue.offer {
            queue.offer { recorded.add(42) }
            queue.offer { recorded.add(43) }
            throw SecurityException("synthetic route failure")
        }
        yield()
        assertFalse(queue.running)
        assertEquals(listOf(799, 43), recorded)
    }
}
