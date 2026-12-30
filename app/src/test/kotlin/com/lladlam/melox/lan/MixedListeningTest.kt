package com.lladlam.melox.lan

import com.lladlam.melox.miplay.MiPlayHandshake
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MixedListeningTest {
    @Test fun lanFirstKeepsTheRunningStreamAndEnablesTheMirrorAfterConfirmation() = runBlocking {
        val steps = mutableListOf<String>()
        val joined = joinListeningSpeaker(emptySet(), { steps.add("connected"); true },
            { steps.add("mirror") }, { error("no new selection") }, { error("must not restart LAN") })
        assertTrue(joined)
        assertEquals(listOf("connected", "mirror"), steps)
    }

    @Test fun miPlayFirstKeepsTheMirrorDuringLanActivation() {
        var live = false
        assertTrue(activateListeningGroup(true, { live = it; true }, { error("lost MiPlay") }))
        assertTrue(live)
    }

    @Test fun failedOrCancelledNegotiationLeavesExclusiveCastAlone() = runBlocking {
        for (cancel in listOf(false, true)) {
            val request = MiPlayHandshake("speaker")
            val result = joinListeningSpeaker(setOf("lan"), {
                request.connect({ true }, {}, {
                    if (cancel) request.cancel() else request.onState("speaker", -1)
                }, {}, {}) == MiPlayHandshake.Result.Connected
            }, { error("unmuted early") }, { setOf("lan") }, { error("started LAN") })
            assertFalse(result)
        }
    }

    @Test fun changedSelectionDuringHandshakeCannotStartAnotherReceiver() = runBlocking {
        assertFalse(joinListeningSpeaker(setOf("first"), { true }, {}, { setOf("second") },
            { error("unexpected recipient") }))
    }

    @Test fun explicitJoinStartsTheConfirmedSelectionOnlyOnce() = runBlocking {
        var count = 0
        val peers = setOf("a", "b")
        assertTrue(joinListeningSpeaker(peers, { true }, {}, { peers }, { count++; true }))
        assertEquals(1, count)
    }

    @Test fun onlySuccessfulExclusiveCastDisconnectsTheMirror() {
        var disconnected = 0
        assertFalse(activateListeningGroup(false, { false }, { disconnected++ }))
        assertEquals(0, disconnected)
        assertTrue(activateListeningGroup(false, { !it }, { disconnected++ }))
        assertEquals(1, disconnected)
    }

    @Test fun mixedStatusRequiresBothLiveRoutes() {
        assertNull(mixedListeningLabel(0, 1, true))
        assertNull(mixedListeningLabel(2, 0, true))
        assertNull(mixedListeningLabel(2, 1, false))
        assertEquals("一起听 · 5 台", mixedListeningLabel(2, 3, true))
    }
}
