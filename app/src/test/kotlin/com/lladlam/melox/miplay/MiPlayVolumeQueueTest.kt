package com.lladlam.melox.miplay

import org.junit.Assert.*
import org.junit.Test

class MiPlayVolumeQueueTest {
    private val queue = MiPlayVolumeQueue()
    private val commands = mutableListOf<Pair<List<String>, Int>>()
    private val reads = mutableListOf<String>()
    private val unknown = mutableListOf<String>()
    private val both = listOf("left", "right")

    private fun tick(now: Long) {
        queue.tick(now, { ids, level -> commands.add(ids.toList() to level) },
            { reads.add(it) }, { unknown.add(it) })
    }

    @Test fun shareOneCommandThenKeepLastIntentPerSpeaker() {
        queue.set(both, .29f)
        tick(0)
        queue.set(both, .4f)
        queue.set(both, .55f)
        queue.set(listOf("right"), .44f)
        tick(100)
        assertEquals(listOf(both to 29, listOf("left") to 55, listOf("right") to 44), commands)
    }

    @Test fun earlierReportsCannotPullBackAnActiveDrag() {
        queue.set(both, .1f)
        tick(0)
        queue.set(listOf("left"), .4f)
        assertNull(queue.report("left", 10.0))
        assertEquals(10, queue.report("right", 10.0))
        tick(100)
        assertEquals(40, queue.report("left", 40.0))
        assertNull(queue.report("left", 12.0))
        tick(599)
        assertTrue(reads.isEmpty())
        tick(600)
        assertEquals(listOf("left"), reads)
        assertEquals(39, queue.report("left", 39.0))
        assertFalse(queue.hasWork)
        assertEquals(12, queue.report("right", 12.0))
    }

    @Test fun removedDeviceAndLateJoinerDoNotReceiveAnOldDrag() {
        val members = both.toMutableList()
        queue.set(members, .5f)
        queue.remove("right")
        members.add("new")
        tick(0)
        assertEquals(listOf(listOf("left") to 50), commands)
        queue.remove("left")
        assertFalse(queue.hasWork)
        tick(500)
        assertTrue(reads.isEmpty())
    }

    @Test fun sameIntegerLevelIsNotSentTwiceAndTimeoutOnlyReadsOnce() {
        queue.set(both, .701f)
        tick(0)
        queue.set(both, .702f)
        tick(100)
        tick(500)
        tick(1_000)
        queue.report("right", 70.0)
        tick(2_000)
        tick(9_000)
        assertEquals(both, reads)
        assertEquals(listOf("left"), unknown)
        assertEquals(listOf(both to 70), commands)
        assertFalse(queue.hasWork)
    }

    @Test fun invalidValuesAreIgnoredAndWritesRoundedToNearestPercent() {
        assertNull(queue.set(both, Float.NaN))
        assertNull(queue.set(emptyList(), .5f))
        assertNull(queue.report("left", -1.0))
        assertNull(queue.report("left", Double.NaN))
        assertNull(queue.report("left", 101.0))
        assertEquals(100, queue.set(both, 1.02f))
        assertEquals(0, queue.set(both, -.02f))
        assertEquals(25, queue.set(both, .249f))
    }
}
