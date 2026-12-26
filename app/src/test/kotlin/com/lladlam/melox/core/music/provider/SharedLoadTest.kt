package com.lladlam.melox.core.music.provider

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SharedLoadTest {
    @Test fun manyWaitersOneRequestAndNoCrossAccountLeaks() = runBlocking {
        val cache = SharedLoad<String, Int>(this, 2, 500L) { 0L }
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        val jobs = List(80) { async { cache.get("qq/u1") { calls++; gate.await(); 42 } } }
        yield()
        jobs.take(40).forEach { it.cancel() }
        gate.complete(Unit)
        assertTrue(jobs.drop(40).awaitAll().all { it == 42 })
        assertEquals(1, calls)
        assertEquals(7, cache.get("qq/u2") { 7 })
        assertEquals(42, cache.get("qq/u1") { 5 })
        assertEquals(9, cache.get("netease/u1") { 9 })
        assertNull(cache.peek("qq/u2"))
    }

    @Test fun failedRefreshRetainsLastGoodUntilExpiryAndFailureNeverPoisonsNextLoad() = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var now = 1L
        val cache = SharedLoad<Int, String>(owner, 2, 50L) { now }
        try {
            assertTrue(runCatching { cache.get(1) { error("offline") } }.isFailure)
            assertNull(cache.peek(1))
            assertEquals("first", cache.get(1) { "first" })
            assertTrue(runCatching { cache.get(1, true) { throw java.io.IOException() } }.isFailure)
            assertEquals("first", cache.peek(1))
            now += 50
            assertNull(cache.peek(1))
            assertEquals("second", cache.get(1) { "second" })
            cache.trim()
            assertNull(cache.peek(1))
        } finally { owner.cancel() }
    }
}
