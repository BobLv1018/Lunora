package com.lladlam.melox.playback

import org.junit.Assert.*
import org.junit.Test

class IslandUpdatesTest {
    private val queue = IslandUpdates<String>()
    private val frames = mutableListOf<String?>()

    @Test fun pendingLyricsCannotRebindDuringTransportEvenIfOldTimerFires() {
        queue.flush(requireNotNull(queue.offer("playing", 0L))) { frames.add(it) }
        val old = requireNotNull(queue.offer("next lyric", 2_000L))
        queue.beginTransport(old - 1L)
        val paused = requireNotNull(queue.offer("paused", old - 1L))
        assertTrue(queue.inTransport(old))
        queue.flush(old) { fail("stale timer") }
        queue.flush(paused - 1L) { fail("early update") }
        assertFalse(queue.inTransport(paused))
        queue.flush(paused) { frames.add(it) }
        assertEquals(listOf("playing", "paused"), frames)
    }

    @Test fun rapidResumeBeforeDismissalKeepsTheSameCard() {
        queue.flush(requireNotNull(queue.offer("playing", 0L))) { frames.add(it) }
        queue.beginTransport(2_000L)
        val dismiss = requireNotNull(queue.offer(null, 2_000L))
        queue.beginTransport(2_980L)
        assertNull(queue.offer("playing", 2_980L))
        queue.flush(dismiss) { fail("removed a resumed card") }
        assertEquals("playing", queue.published)
        val next = requireNotNull(queue.offer("following lyric", 3_250L))
        assertTrue(next >= 3_730L)
        queue.flush(next) { frames.add(it) }
        assertEquals(listOf("playing", "following lyric"), frames)
    }

    @Test fun successiveTapsPreserveOnlyTheFinalPlaybackState() {
        queue.flush(requireNotNull(queue.offer("playing", 0L))) { frames.add(it) }
        var due: Long? = null
        repeat(101) { index ->
            val now = 1_000L + index * 30L
            queue.beginTransport(now)
            due = queue.offer(if (index % 2 == 0) "paused" else "playing", now)
            queue.flush(now + 29L) { fail("intermediate state") }
        }
        queue.flush(requireNotNull(due)) { frames.add(it) }
        assertEquals(listOf("playing", "paused"), frames)
    }

    @Test fun skipAndMetadataEventsPublishOnlyTheFinalSong() {
        val due = requireNotNull(queue.offer("old", 0L))
        assertNull(queue.offer(null, 25L))
        assertNull(queue.offer("new", 40L))
        assertNull(queue.offer("new with lyrics", 100L))
        queue.flush(due) { frames.add(it) }
        assertEquals(listOf("new with lyrics"), frames)
        assertNull(queue.offer("new with lyrics", due + 10L))
    }

    @Test fun pauseResumeDoesNotDestroyAndRecreateTheIsland() {
        queue.flush(requireNotNull(queue.offer("song", 0L))) { frames.add(it) }
        val due = requireNotNull(queue.offer(null, 2_000L))
        assertNull(queue.offer("song", 2_100L))
        queue.flush(due) { frames.add(it) }
        assertEquals(listOf("song"), frames)
        queue.flush(requireNotNull(queue.offer(null, 4_000L))) { frames.add(it) }
        assertEquals(listOf("song", null), frames)
        assertNull(queue.offer(null, 5_000L))
    }

    @Test fun screenOffAndDisableDiscardPendingWork() {
        queue.offer("a", 0L)
        queue.cancelPending()
        queue.flush(500L) { fail("stale frame") }
        val due = requireNotNull(queue.offer("b", 1_000L))
        queue.flush(due) { frames.add(it) }
        queue.offer("c", 1_500L)
        assertTrue(queue.clear())
        assertFalse(queue.clear())
        queue.flush(4_000L) { fail("disabled") }
        assertNull(queue.published)
    }

    @Test fun continuousUpdatesCannotStarveTheLatestFrameOrFloodSystemUi() {
        var due: Long? = null
        val timestamps = mutableListOf<Long>()
        for (now in 0L until 30_000L step 10L) {
            if (now == due) {
                due = null
                queue.flush(now) { timestamps.add(now) }
            }
            queue.offer(now.toString(), now)?.let { scheduled ->
                assertNull(due)
                due = scheduled
            }
        }
        queue.flush(requireNotNull(due)) { frames.add(it) }
        assertEquals("29990", frames.single())
        assertTrue(timestamps.size in 19..20)
        assertTrue(timestamps.zipWithNext().all { (a, b) -> b - a >= 1_500L })
    }
}
