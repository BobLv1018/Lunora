package com.lladlam.melox.ui.player

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class PlayerPullSeekerTest {
    @Test fun movesAreCoalescedAndCanReverseToTheStartingPoint() = runBlocking {
        val frames = Channel<Unit>(Channel.UNLIMITED)
        val delivered = mutableListOf<Float>()
        val input = PlayerPullSeeker(this, { frames.receive() }, { delivered.add(it) })
        input.submit(.02f)
        val first = input.runner
        repeat(800) { input.submit(it / 1000f) }
        assertSame(first, input.runner)
        assertEquals(listOf(.02f), delivered)
        frames.send(Unit)
        yield()
        input.submit(.6f)
        input.submit(0f)
        input.submit(Float.NaN)
        frames.send(Unit)
        frames.send(Unit)
        first!!.join()
        assertEquals(listOf(.02f, .799f, 0f), delivered)
    }

    @Test fun interruptedGestureCannotMoveTheNextSession() = runBlocking {
        val frames = Channel<Unit>(Channel.UNLIMITED)
        val delivered = mutableListOf<Float>()
        val input = PlayerPullSeeker(this, { frames.receive() }, { delivered.add(it) })
        input.submit(.1f)
        input.submit(.85f)
        input.cancel()
        input.submit(.2f)
        frames.send(Unit)
        input.runner!!.join()
        assertEquals(listOf(.1f, .2f), delivered)
    }

    @Test fun noConcurrentCallsWhenTheFirstTransitionIsSuspended() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val delivered = mutableListOf<Float>()
        val input = PlayerPullSeeker(this, {}, {
            delivered.add(it)
            gate.await()
        })
        input.submit(.12f)
        input.submit(.18f)
        input.submit(.28f)
        assertEquals(listOf(.12f), delivered)
        gate.complete(Unit)
        input.runner!!.join()
        assertEquals(listOf(.12f, .28f), delivered)
    }
}
