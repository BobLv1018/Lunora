package com.lladlam.melox.ui.player

import org.junit.Assert.*
import org.junit.Test

class QueueSafetyTest {
    @Test fun duplicateAndSuffixCollisionsStayUnique() {
        val seen = mutableSetOf<String>()
        val ids = listOf("abc@2", "abc", "abc", "abc@2#1", "abc@2", "title")
        val rows = ids.mapIndexed { index, raw -> uniqueQueueEntryId(raw, index, seen) }
        assertEquals(ids.size, rows.distinct().size)
        assertEquals(rows.toSet(), seen)
    }

    @Test fun staleDragCannotReorderHistoryOrThrowOnLastTrack() {
        assertNull(queueMoveTarget(3, 4, 2, 3))
        assertNull(queueMoveTarget(0, 0, 0, 1))
        assertNull(queueMoveTarget(0, 3, 3, 2))
        assertNull(queueMoveTarget(1, 3, 1, 2))
        assertEquals(2, queueMoveTarget(1, 4, 3, -2))
        assertEquals(3, queueMoveTarget(1, 4, 2, 8))
        assertEquals(0, queueMoveTarget(-1, 4, 2, 0))
    }

    private fun duration(vararg ms: Long) = queueDuration(ms.mapIndexed { index, value ->
        MeloXQueueEntry(index, "e$index", "m$index", "T", "A", null, value)
    })

    @Test fun queueTotalsAreAccurateAndOnlyShownWhenKnown() {
        assertEquals("22:20", duration(268000, 268000, 268000, 268000, 268000))
        assertEquals("1:00:01", duration(3_599_500, 1500))
        assertNull(duration(1000, 0))
        assertNull(duration(1000, -1))
        assertNull(duration(1000, Long.MAX_VALUE))
        assertNull(duration())
    }
}
