package com.lladlam.melox.ui.tv

import org.junit.Assert.*
import org.junit.Test

class TvSeekPreviewTest {
    @Test fun onlyLastDirectionCanCommitOnce() {
        val seek = TvSeekPreview(60_000L)
        seek.press(1, 20_000L)
        seek.press(1, 20_000L)
        seek.press(-1, 20_000L)
        assertNull(seek.release(1))
        assertEquals(30_000L, seek.release(-1))
        assertNull(seek.release(-1))
    }

    @Test fun orphanKeyRepeatsCannotSeekAfterSongChangeOrFocusLoss() {
        val seek = TvSeekPreview(90_000L)
        seek.press(1, 0, repeated = true)
        assertNull(seek.release(1))
        seek.press(1, 10_000)
        seek.press(1, 10_000, repeated = true)
        assertEquals(30_000L, seek.release(1))
        seek.press(-1, 42_000)
        seek.cancel()
        seek.press(-1, 42_000, repeated = true)
        assertNull(seek.release(-1))
    }

    @Test fun focusLossDiscardsPreview() {
        val seek = TvSeekPreview(60_000L)
        seek.press(-1, 32_000L)
        seek.cancel()
        assertNull(seek.release(-1))
        seek.press(1, 40_000L)
        assertEquals(50_000L, seek.release(1))
    }

    @Test fun shortTrackAndLongDurationStayInBounds() {
        val seek = TvSeekPreview(500L)
        seek.press(1, 0L)
        assertEquals(500L, seek.release(1))
        seek.press(-1, 500L)
        assertEquals(0L, seek.release(-1))
        val long = TvSeekPreview(Long.MAX_VALUE)
        long.press(1, Long.MAX_VALUE - 1)
        assertEquals(Long.MAX_VALUE, long.release(1))
    }
}
