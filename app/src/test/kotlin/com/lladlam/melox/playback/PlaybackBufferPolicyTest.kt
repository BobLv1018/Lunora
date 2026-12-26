package com.lladlam.melox.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackBufferPolicyTest {
    @Test fun playbackOwnsBandwidthWhileLoadingOrLowOnAudio() {
        assertFalse(PlaybackBufferPolicy.canPrefetch(false, 6_000L, 7_000L, 210_000L))
        assertFalse(PlaybackBufferPolicy.canPrefetch(true, 49_000L, 50_000L, 210_000L))
        assertFalse(PlaybackBufferPolicy.canPrefetch(false, 0L, 0L, -1L))
        assertTrue(PlaybackBufferPolicy.canPrefetch(false, 45_000L, 50_000L, 210_000L))
        assertTrue(PlaybackBufferPolicy.canPrefetch(false, 1_000L, 8_000L, 8_000L))
        assertTrue(PlaybackBufferPolicy.HEAD_BYTES in 1L..1_048_576L)
    }

    @Test fun localAndOfflineItemsDoNotHoldTheWifiLock() {
        for (scheme in listOf("file", "content", "asset", null, "")) {
            assertFalse(PlaybackBufferPolicy.needsNetwork(scheme, false))
        }
        assertFalse(PlaybackBufferPolicy.needsNetwork("melox", true))
        assertTrue(PlaybackBufferPolicy.needsNetwork("melox", false))
        assertTrue(PlaybackBufferPolicy.needsNetwork("https", false))
    }

    @Test fun slowProgressDoesNotTearDownTheActiveLoader() {
        val watch = BufferingWatch()
        for (second in 0L..25L) {
            assertEquals(0L, watch.stalledFor(second * 1_000, second * 120))
        }
        assertEquals(12_000L, watch.stalledFor(37_000L, 3_000L))
        assertEquals(0L, watch.stalledFor(37_150L, 3_120L))
    }

    @Test fun pausedTimeAndOtherSongsDoNotExhaustTheRetryBudget() {
        val watch = BufferingWatch()
        assertEquals(0L, watch.stalledFor(1_000L, 400L))
        assertEquals(9_000L, watch.stalledFor(10_000L, 400L))
        watch.reset()
        assertEquals(0L, watch.stalledFor(90_000L, 0L))
        assertEquals(2_000L, watch.stalledFor(92_000L, 0L))
    }

    @Test fun cursorCannotMoveAnotherPlaylistOrTrackToAnOldPosition() {
        assertTrue(MeloXPlaybackQueueStore.matchesCursor(5L, 5L, "abc", "abc"))
        assertFalse(MeloXPlaybackQueueStore.matchesCursor(6L, 5L, "abc", "abc"))
        assertFalse(MeloXPlaybackQueueStore.matchesCursor(5L, 5L, "def", "abc"))
        assertFalse(MeloXPlaybackQueueStore.matchesCursor(5L, 5L, null, null))
        assertFalse(MeloXPlaybackQueueStore.matchesCursor(0L, -1L, "abc", "abc"))
    }
}
