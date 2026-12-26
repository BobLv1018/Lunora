package com.lladlam.melox.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class MeloXProgressClockTest {
    @Test
    fun progressAdvancesBetweenControllerPolls() {
        assertEquals(12_500L, interpolatedPlaybackPositionMs(10_000L, 1_000L, 3_500L, 60_000L))
    }

    @Test
    fun progressNeverPassesTheKnownDuration() {
        assertEquals(60_000L, interpolatedPlaybackPositionMs(59_800L, 1_000L, 5_000L, 60_000L))
    }

    @Test
    fun unknownDurationAndBackwardClockAreSafe() {
        assertEquals(15_000L, interpolatedPlaybackPositionMs(15_000L, 0L, 0L, 0L))
        assertEquals(15_000L, interpolatedPlaybackPositionMs(15_000L, 5_000L, 1_000L, 0L))
    }
    @Test
    fun staleRemoteTimeAndCorruptDurationsDoNotWrapOrJumpPastTheEnd() {
        assertEquals(500L, presentationClockMs(800, 10, 90, 500, false, 1f))
        assertEquals(900L, presentationClockMs(300, Long.MAX_VALUE-600, Long.MAX_VALUE, 0, true, 1f))
        assertEquals(Long.MAX_VALUE, interpolatedPlaybackPositionMs(Long.MAX_VALUE - 2, 0, 10, 0))
        assertEquals(12L, interpolatedPlaybackPositionMs(12, 10, 40, 135, Float.NaN))
        assertEquals(12L, interpolatedPlaybackPositionMs(12, 10, 40, 135, Float.POSITIVE_INFINITY))
        assertEquals(12L, interpolatedPlaybackPositionMs(12, Long.MIN_VALUE, 20, 135))
        assertEquals(60_000L, presentationClockMs(12, 10, 40, 135, true, 1f, incomingMs = 60_000))
        assertEquals(3_888_000_001L, interpolatedPlaybackPositionMs(0, 0, 3_888_000_001L, 0))
    }

    @Test
    fun seventyTwoHoursOfVirtualPollingRemainAnchoredAfterPausesAndTrackChanges() {
        val uptime = 2_147_483_500L
        val period = 500L
        val quarterRates = intArrayOf(3, 4, 5, 6, 8)
        var position = 0L
        var duration = 158_074L
        var track = 0
        repeat(72 * 3600 * 2) { i ->
            val anchor = uptime + i * period
            val active = i % 217 !in 0..6
            val rate = quarterRates[(i / 113) % quarterRates.size]
            val speed = rate / 4f
            val expected = { elapsed: Long ->
                minOf(duration, position + if (active) elapsed * rate / 4L else 0L)
            }
            for (elapsed in 0L..period step 100L) {
                assertEquals(expected(elapsed),
                    presentationClockMs(position, anchor, anchor + elapsed, duration, active, speed))
            }
            if (i % 23 == 0) assertEquals(expected(1_000),
                presentationClockMs(position, anchor, anchor + 96_000, duration, active, speed))
            position = expected(period)
            if (position == duration) {
                position = 0L
                track++
                duration = 95_237L + (track * 7439L % 319_119L)
            }
        }
        org.junit.Assert.assertTrue(track > 1_000)
    }
}
