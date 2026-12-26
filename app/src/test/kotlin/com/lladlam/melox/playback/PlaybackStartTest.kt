package com.lladlam.melox.playback

import com.lladlam.melox.ui.player.interpolatedPlaybackPositionMs
import org.junit.Assert.*
import org.junit.Test

class PlaybackStartTest {
    @Test fun nativeStartAccumulatesFortyMillisecondsBeforeFirstCallback() {
        for (rate in listOf(8000, 44100, 48000, 96000, 192000)) {
            val frames = rate / 25L
            assertFalse(readyForNativeStart(frames - 1, 0, rate, false, 20))
            assertTrue(readyForNativeStart(frames, 0, rate, false, 20))
        }
    }

    @Test fun shortClipResumeAndSlowDecoderDoNotWaitForever() {
        assertTrue(readyForNativeStart(80, 0, 48000, true, 0))
        assertTrue(readyForNativeStart(80, 0, 48000, false, 80))
        assertTrue(readyForNativeStart(8000, 7999, 48000, false, 0))
        assertFalse(readyForNativeStart(0, 0, 48000, true, 500))
        assertFalse(readyForNativeStart(8000, 8000, 48000, true, 500))
    }

    @Test fun clockRespectsPauseSpeedAndResyncAfterBuffering() {
        assertEquals(0L, interpolatedPlaybackPositionMs(0, 100, 1500, 10000, 0f))
        assertEquals(300L, interpolatedPlaybackPositionMs(0, 1500, 1700, 10000, 1.5f))
        assertEquals(400L, interpolatedPlaybackPositionMs(300, 1700, 1900, 10000, .5f))
        assertEquals(10000L, interpolatedPlaybackPositionMs(9990, 1500, 1700, 10000, 2f))
    }
}
