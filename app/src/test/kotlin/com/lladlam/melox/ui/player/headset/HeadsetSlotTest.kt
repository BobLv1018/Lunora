package com.lladlam.melox.ui.player.headset

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class HeadsetSlotTest {
    private class FakeLink : HeadsetLink {
        override val state = MutableStateFlow(PanelState())
        val writes = mutableListOf<Change>()
        val opened = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        override suspend fun run() {
            opened.complete(Unit)
            try { awaitCancellation() } finally { closed.complete(Unit) }
        }
        override fun select(change: Change) { writes.add(change) }

        fun reply(vararg keys: Setting, percent: Int = 70) {
            state.value = PanelState(HeadsetReport(
                battery = mapOf("左耳" to Battery(percent)),
                controls = keys.associateWith { DeviceOption(0, toggle) }
            ), "ready", loading = false, writable = true)
        }
    }

    private val change = Change(Setting.Dual, 1)
    private fun checkSlot(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withTimeout(3500) { block() }
    }

    @Test fun startupIsReadOnlyAndReleasesTheChannel() = checkSlot {
        val first = FakeLink()
        val slot = HeadsetSlot(this, now = { 10 }, settleMs = 0) { first }
        slot.resume()
        first.opened.await()
        first.reply(Setting.Dual)
        first.closed.await()
        assertFalse(slot.state.value.writable)
        assertTrue(slot.state.value.report.allows(Setting.Dual, 1))
        slot.select(change)
        assertTrue(first.writes.isEmpty())
    }

    @Test fun sheetAdoptsRunningProbeAndBatchesLateReplies() = checkSlot {
        val fake = FakeLink()
        var connections = 0
        val ready = mutableListOf<Int>()
        val slot = HeadsetSlot(this, now = { 100 }, settleMs = 75,
            onReady = { n, _ -> ready.add(n) }) { connections++; fake }
        slot.resume()
        fake.opened.await()
        slot.attach()
        try {
            fake.reply(Setting.Wear)
            yield()
            assertTrue(slot.state.value.loading)
            fake.reply(Setting.Wear, Setting.Dual)
            val shown = slot.state.first { !it.loading }
            assertEquals(2, shown.report.controls.size)
            assertEquals(listOf(2), ready)
            assertEquals(1, connections)
            slot.select(Change(Setting.Spatial, 1))
            slot.select(change)
            assertEquals(listOf(change), fake.writes)
        } finally { slot.detach() }
        fake.closed.await()
    }

    @Test fun otherActivityReusesReportButWaitsForLiveConfirmation() = checkSlot {
        val memory = HeadsetMemory()
        val fake = FakeLink()
        val host = HeadsetSlot(this, now = { 10 }, settleMs = 0, memory = memory) { fake }
        host.resume()
        fake.opened.await()
        fake.reply(Setting.Dual)
        fake.closed.await()
        host.pause()
        val current = FakeLink()
        val detail = HeadsetSlot(this, now = { 20 }, settleMs = 0, memory = memory) { current }
        detail.resume()
        assertFalse(current.opened.isCompleted)
        detail.attach()
        try {
            assertTrue(detail.state.value.report.detected)
            assertFalse(detail.state.value.writable)
            detail.select(change)
            assertTrue(current.writes.isEmpty())
            current.opened.await()
            current.reply(Setting.Wear)
            val update = detail.state.first { it.writable }
            assertFalse(update.report.controls.containsKey(Setting.Dual))
            detail.select(change)
            assertTrue(current.writes.isEmpty())
        } finally { detail.detach() }
    }

    @Test fun refreshCancelsOldReaderAndIgnoresStaleResponse() = checkSlot {
        val old = FakeLink()
        val next = FakeLink()
        var counter = 0
        val slot = HeadsetSlot(this, now = { 30 }, settleMs = 0) {
            if (counter++ == 0) old else next
        }
        slot.attach()
        slot.resume()
        try {
            old.opened.await()
            old.reply(Setting.Wear)
            slot.state.first { it.writable }
            slot.refresh()
            assertFalse(slot.state.value.writable)
            next.opened.await()
            assertTrue(old.closed.isCompleted)
            next.reply(Setting.Dual)
            slot.state.first { it.writable }
            old.reply(Setting.Wear)
            yield()
            assertEquals(setOf(Setting.Dual), slot.state.value.report.controls.keys)
            slot.pause()
            slot.select(change)
            assertTrue(next.writes.isEmpty())
            next.closed.await()
        } finally { slot.detach() }
    }

    @Test fun sameModelDoesNotShareStateAndExpiredReadIsNotReused() {
        val left = HeadsetMemory()
        val right = HeadsetMemory()
        val device = HeadsetReport(controls = mapOf(Setting.Wear to DeviceOption(0, toggle)))
        left.store(device, 1000)
        assertNull(right.recent(1001))
        assertEquals(device, left.recent(91000))
        assertNull(left.recent(91001))
        assertNull(left.recent(999))
        right.store(HeadsetReport(), 10)
        assertNull(right.recent(10))
    }

    @Test fun timeoutClosesWithoutInventingCapabilities() = checkSlot {
        val fake = FakeLink()
        val slot = HeadsetSlot(this, now = { 1 }, timeoutMs = 75) { fake }
        slot.resume()
        fake.closed.await()
        val state = slot.state.value
        assertFalse(state.writable || state.loading || state.report.detected)
        assertTrue(state.status.contains("超时"))
    }

    @Test fun failureKeepsRecentReadOnlyDataAndCanRetry() = checkSlot {
        val memory = HeadsetMemory()
        memory.store(HeadsetReport(controls = mapOf(Setting.Dual to DeviceOption(0, toggle))), 10)
        val fake = FakeLink()
        var fail = true
        val slot = HeadsetSlot(this, now = { 20 }, settleMs = 0, memory = memory) {
            if (fail) throw IOException()
            fake
        }
        slot.resume()
        slot.attach()
        try {
            val error = slot.state.first { !it.loading }
            assertTrue(error.report.detected && !error.writable)
            fail = false
            slot.refresh()
            fake.opened.await()
            fake.reply(Setting.Dual)
            assertTrue(slot.state.first { !it.loading }.writable)
        } finally { slot.detach() }
    }

    private fun FakeLink.busy() {
        state.value = PanelState(loading = false, status = "busy", retryable = true)
    }

    @Test fun visiblePageRecoversWithoutManualRefresh() = checkSlot {
        val old = FakeLink()
        val next = FakeLink()
        var calls = 0
        val slot = HeadsetSlot(this, now = { 20 }, settleMs = 0, retryMs = 10) {
            if (++calls == 1) old else next
        }
        slot.resume()
        old.opened.await()
        slot.attach()
        try {
            old.busy()
            next.opened.await()
            assertTrue(old.closed.isCompleted)
            assertTrue(slot.state.value.loading)
            slot.select(change)
            next.reply(Setting.Dual)
            assertTrue(slot.state.first { it.writable }.report.detected)
            assertTrue(next.writes.isEmpty())
            assertEquals(2, calls)
        } finally { slot.detach() }
    }

    @Test fun retryStopsAfterTwoFreshSessions() = checkSlot {
        var calls = 0
        val slot = HeadsetSlot(this, now = { 0 }, retryMs = 5) {
            calls++
            FakeLink().apply { busy() }
        }
        slot.attach()
        slot.resume()
        try {
            assertEquals("busy", slot.state.first { !it.loading }.status)
            assertEquals(3, calls)
        } finally { slot.detach() }
    }

    @Test fun closingDuringBackoffCancelsRetry() = checkSlot {
        val first = FakeLink()
        var calls = 0
        val slot = HeadsetSlot(this, now = { 0 }, retryMs = 120) { calls++; first }
        slot.attach()
        slot.resume()
        first.opened.await()
        first.busy()
        first.closed.await()
        slot.detach()
        delay(180)
        assertEquals(1, calls)
    }

    @Test fun preloadNeverRetriesOnItsOwn() = checkSlot {
        var calls = 0
        val slot = HeadsetSlot(this, now = { 0 }, retryMs = 5) {
            calls++
            FakeLink().apply { busy() }
        }
        slot.resume()
        slot.state.first { !it.loading }
        assertEquals(1, calls)
        slot.pause()
    }

    @Test fun disconnectCannotLeaveControlsEnabled() = checkSlot {
        val fake = FakeLink()
        val slot = HeadsetSlot(this, now = { 100 }, settleMs = 0) { fake }
        slot.resume()
        slot.attach()
        fake.opened.await()
        fake.reply(Setting.Dual)
        slot.state.first { it.writable }
        fake.state.value = PanelState(status = "disconnected", loading = false)
        fake.closed.await()
        slot.select(change)
        assertFalse(slot.state.value.writable)
        assertTrue(fake.writes.isEmpty())
        slot.detach()
    }
}
