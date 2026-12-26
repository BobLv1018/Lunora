package com.lladlam.melox.playback

import org.junit.Assert.*
import org.junit.Test

class OutputModeTest {
    @Test fun defaultAndInvalidOptionsUseTheSystemOutput() {
        assertEquals(OutputMode.Track, OutputMode.parse(""))
        assertEquals(OutputMode.Track, OutputMode.parse("broken"))
        assertEquals(4, OutputMode.entries.map { it.code }.distinct().size)
        OutputMode.entries.forEach { assertEquals(it, OutputMode.parse(it.name)) }
    }

    @Test fun onlyNativePcm16MonoOrStereoIsAdmitted() {
        for (mode in OutputMode.entries) {
            assertFalse(mode.acceptsPcm(37, 6, 48000, 2))
            assertFalse(mode.acceptsPcm(37, 2, 48000, 4))
            assertFalse(mode.acceptsPcm(37, 0, 48000, 2))
            assertFalse(mode.acceptsPcm(37, 2, 0, 2))
            assertFalse(mode.acceptsPcm(37, 1, 384000, 2))
            assertEquals(mode == OutputMode.OpenSL, mode.acceptsPcm(24, 2, 44100, 2))
            assertEquals(mode != OutputMode.Track, mode.acceptsPcm(37, 2, 96000, 2))
        }
    }

    @Test fun endOfTrackNeverWaitsForAPhantomFrame() {
        for (rate in listOf(8000, 44100, 48000, 96000, 192000)) {
            for (frames in listOf(0L, 1L, 17L, 191L, 512L, 44101L, 123456789L)) {
                val time = playoutMicros(frames, rate)
                assertEquals(frames, time * rate / 1_000_000L)
            }
        }
    }
}
