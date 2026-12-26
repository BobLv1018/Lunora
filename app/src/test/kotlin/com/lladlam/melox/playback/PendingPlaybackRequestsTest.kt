package com.lladlam.melox.playback

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingPlaybackRequestsTest {
    private val pending = PendingPlaybackRequests<String, String>(Any())
    private val first = CompletableFuture<String>()
    private val second = CompletableFuture<String>()
    private val key = "melox://track/12?quality=high"

    @Test fun simultaneousRequestsShareTheResolvedValue() {
        assertNull(pending.claim(key, first))
        assertSame(first, pending.claim(key, second))
        first.complete("stream")
        assertEquals("stream", pending.join(key, first, 50))
    }

    @Test fun onlyTheReplacementCanPublishAfterATimeout() {
        assertNull(pending.claim(key, first))
        val failure = runCatching { pending.join(key, first, 1) }.exceptionOrNull()
        assertTrue(failure is IOException && failure.cause is TimeoutException)
        assertNull(pending.claim(key, second))
        val writes = mutableListOf<String>()
        pending.publish(key, first) { writes += "late" }
        pending.remove(key, first)
        pending.publish(key, second) { writes += "fresh" }
        assertEquals(listOf("fresh"), writes)
    }

    @Test fun failedLookupCanBeRetriedWithoutWaitingForItsFinallyBlock() {
        pending.claim(key, first)
        val reason = IOException("Unavailable")
        first.completeExceptionally(reason)
        assertSame(reason, runCatching { pending.join(key, first, 20) }.exceptionOrNull()?.cause)
        assertNull(pending.claim(key, second))
        pending.remove(key, first)
        assertSame(second, pending.claim(key, CompletableFuture()))
    }

    @Test fun invalidationMatchesOnlyTheRequestedTrackAcrossVariants() {
        val other = "melox://track/123?quality=high"
        val variant = "melox://track/12#cached"
        pending.claim(key, first)
        pending.claim(variant, CompletableFuture())
        pending.claim(other, second)
        pending.invalidate { playbackResourcePath(it) == "melox://track/12" }
        pending.publish(key, first) { error("Revoked URL published") }
        assertNull(pending.claim(key, CompletableFuture()))
        assertNull(pending.claim(variant, CompletableFuture()))
        assertSame(second, pending.claim(other, CompletableFuture()))
    }
}
