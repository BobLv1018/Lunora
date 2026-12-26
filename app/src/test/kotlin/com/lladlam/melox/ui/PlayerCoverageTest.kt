package com.lladlam.melox.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverageTest {
    @Test fun onlyAnUninterruptedFullFrameCanSkipDrawingTheDashboard() {
        for (flags in 0..63) {
            fun flag(i: Int) = flags and (1 shl i) != 0
            val hide = playerCanOccludePage(flag(0), flag(1), flag(2), flag(3), !flag(4), flag(5), 1f)
            assertEquals("flags=$flags", flags == 63, hide)
        }
        assertFalse(playerCanOccludePage(true, true, true, true, false, true, .9999f))
        assertTrue(playerCanOccludePage(true, true, true, true, false, true, 1f))
    }

    @Test fun closedOrUnboundPlayerNeverHidesTheDock() {
        assertEquals(0f, dockPlayerProgress(false, false, true, true, 1f), 0f)
        assertEquals(0f, dockPlayerProgress(true, false, false, false, 1f), 0f)
        assertEquals(0f, dockPlayerProgress(true, true, true, true, 1f), 0f)
        assertEquals(1f, dockPlayerProgress(true, false, true, true, 0f), 0f)
    }

    @Test fun forwardAndReverseSeekKeepTheirPartialProgress() {
        for (i in 0..100) {
            val progress = i / 100f
            assertEquals(progress, dockPlayerProgress(true, false, true, true, progress, true), 0f)
            assertEquals(progress, dockPlayerProgress(true, false, false, true, progress), 0f)
            assertEquals(progress, dockPlayerProgress(true, false, true, false, progress), 0f)
        }
    }
}
