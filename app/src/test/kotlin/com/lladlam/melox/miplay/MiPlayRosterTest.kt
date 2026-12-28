package com.lladlam.melox.miplay

import org.junit.Assert.*
import org.junit.Test

class MiPlayRosterTest {
    private val roster = MiPlayRoster()

    @Test fun refreshReplacesStaleIdentityButKeepsTwoLiveSpeakers() {
        roster.seen("old", "客厅音箱", "客厅")
        roster.invalidate(0)
        roster.seen("new", "客厅音箱", "客厅")
        assertEquals(listOf("new"), roster.devices.map { it.id })
        roster.seen("old", "客厅音箱", "客厅")
        val rows = miPlayDisplayRows(emptyList(), roster.devices)
        assertEquals(listOf("old", "new"), rows.map { it.id })
        assertEquals(2, rows.map { it.name }.distinct().size)
    }

    @Test fun addressFormatsKeepActiveRoute() {
        val active = MiPlayDevice("AA:BB:CC:DD:EE:FF", "Speaker", "")
        val found = active.copy(id = "aabbccddeeff")
        assertEquals(listOf(active), miPlayDisplayRows(listOf(active), listOf(found)))
    }

    @Test fun transientLossKeepsOrderAndPreviouslyKnownLabels() {
        val first = roster.seen("a", "小爱音箱", "客厅")
        val second = roster.seen("b", "卧室音箱", null)
        roster.lost("a", 0)
        assertFalse(roster.confirmed("a"))
        assertTrue(roster.confirmed("b"))
        assertTrue(roster.rechecking)
        assertFalse(roster.expire(11_999))
        assertEquals(listOf(first, second), roster.devices)
        roster.seen("a", "MiPlay", " ")
        assertTrue(roster.confirmed("a"))
        assertFalse(roster.rechecking)
        assertFalse(roster.expire(12_001))
        assertEquals(listOf(first, second), roster.devices)
    }

    @Test fun duplicateLossDoesNotKeepAnOfflineSpeakerForever() {
        roster.seen("a", "A", null)
        roster.lost("a", 50)
        roster.lost("a", 10_000)
        assertFalse(roster.expire(12_049))
        assertTrue(roster.expire(12_050))
        assertTrue(roster.devices.isEmpty())
        assertFalse(roster.rechecking)
    }

    @Test fun refreshKeepsRowsUntilConfirmedAndUpdatesOnlyTheReturnedDevice() {
        roster.seen("a", "A", null)
        roster.seen("b", "B", null)
        roster.invalidate(100)
        assertEquals(2, roster.devices.size)
        roster.seen("b", "小爱音箱", "卧室")
        assertTrue(roster.expire(12_100))
        assertEquals(listOf(MiPlayDevice("b", "小爱音箱", "卧室")), roster.devices)
    }

    @Test fun lossesAreIndependentAcrossRoomAndRefreshEvents() {
        roster.seen("a", "A", null)
        val b = roster.seen("b", "B", null)
        roster.lost("a", 50)
        roster.invalidate(600)
        assertTrue(roster.expire(12_050))
        assertEquals(listOf(b), roster.devices)
        assertTrue(roster.expire(12_600))
        assertTrue(roster.devices.isEmpty())
    }

    @Test fun invalidOrRepeatedEventsDoNotIntroducePhantomRows() {
        assertNull(roster.seen("  ", "A", null))
        roster.lost(null, 0)
        roster.lost("unknown", 10)
        assertFalse(roster.rechecking)
        repeat(8) { roster.seen("abc", "", null) }
        assertEquals(listOf(MiPlayDevice("abc", "MiPlay", "")), roster.devices)
    }
}
