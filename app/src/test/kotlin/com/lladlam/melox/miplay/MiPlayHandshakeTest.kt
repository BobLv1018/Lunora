package com.lladlam.melox.miplay

import com.lladlam.melox.miplay.MiPlayHandshake.Phase
import com.lladlam.melox.miplay.MiPlayHandshake.Result
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class MiPlayHandshakeTest {
    private class Fixture(timeout: Long = 1_000, settle: Long = 5) {
        val request = MiPlayHandshake("speaker-A", timeout, settle)
        var checks = 0
        var prepares = 0
        var plays = 0
        var stops = 0
        val phases = mutableListOf<Phase>()

        suspend fun start(online: () -> Boolean = { true }, respond: () -> Unit): Result =
            request.connect(
                checkOnline = { checks++; online() },
                prepare = { prepares++ },
                play = { plays++; respond() },
                stop = { stops++ },
                phase = { phases += it },
            )
    }

    @Test fun noPlaybackOrRouteReleaseForStaleRow() = runBlocking {
        val f = Fixture()
        assertEquals(Result.Offline, f.start({ false }) { fail("stale target") })
        assertEquals(0, f.prepares)
        assertEquals(0, f.stops)
    }

    @Test fun zeroThenConfirmationUsesOneRequest() = runBlocking {
        val f = Fixture(settle = 1_000)
        val result = f.start {
            f.request.onState("speaker-A", 0)
            launch {
                f.request.onState("speaker-A", 0)
                yield()
                f.request.onState("speaker-A", 1)
            }
        }
        assertEquals(Result.Connected, result)
        assertEquals(1, f.plays)
        assertEquals(0, f.stops)
    }

    @Test fun zeroRechecksSameTargetAndRetriesOnlyOnce() = runBlocking {
        val f = Fixture()
        val result = f.start { f.request.onState("speaker-A", if (f.plays == 1) 0 else 1) }
        assertEquals(Result.Connected, result)
        assertEquals(2, f.checks)
        assertEquals(1, f.prepares)
        assertEquals(2, f.plays)
        assertEquals(listOf(Phase.Checking, Phase.Connecting, Phase.Retrying), f.phases)
        assertEquals(0, f.stops)
    }

    @Test fun twoZeroesNeverProduceAConnectedOrStopEvent() = runBlocking {
        val f = Fixture()
        assertEquals(Result.Rejected, f.start { f.request.onState("speaker-A", 0) })
        assertEquals(2, f.plays)
        assertEquals(0, f.stops)
    }

    @Test fun lostAfterFirstFailureDoesNotSendAnotherCommand() = runBlocking {
        val f = Fixture()
        assertEquals(Result.Offline, f.start({ f.checks == 1 }) { f.request.onState("speaker-A", 0) })
        assertEquals(1, f.plays)
        assertEquals(0, f.stops)
    }

    @Test fun negativeFailureIsTerminal() = runBlocking {
        val f = Fixture()
        assertEquals(Result.Rejected, f.start { f.request.onState("speaker-A", -1) })
        assertEquals(1, f.plays)
        assertEquals(0, f.stops)
    }

    @Test fun unrelatedOrEarlyEventsCannotCompleteRequestAndTimeoutStopsOnce() = runBlocking {
        val f = Fixture(timeout = 20)
        f.request.onState("speaker-A", 1)
        assertEquals(Result.TimedOut, f.start {
            f.request.onState("speaker-B", 1)
            f.request.onState("speaker-A", 2)
        })
        assertEquals(1, f.stops)
    }

    @Test fun cancellingDuringProbeDoesNotTouchOutput() = runBlocking {
        val f = Fixture()
        assertEquals(Result.Cancelled, f.start({ f.request.cancel(); true }) { fail("cancelled") })
        assertEquals(0, f.prepares)
        assertEquals(0, f.stops)
    }

    @Test fun dismissDuringConnectionStopsOnce() = runBlocking {
        val f = Fixture()
        val result = async { f.start {} }
        yield()
        f.request.cancel()
        f.request.cancel()
        f.request.onState("speaker-A", 1)
        assertEquals(Result.Cancelled, result.await())
        assertEquals(1, f.stops)
    }

    @Test fun leavingCompositionStopsPendingCommandExactlyOnce() = runBlocking {
        val f = Fixture()
        val job = launch { f.start {} }
        yield()
        job.cancelAndJoin()
        assertEquals(1, f.stops)
    }
}
