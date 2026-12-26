package com.lladlam.melox.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricsIdleActivityTest {
    @Test fun holdAndReleaseInvalidateOldTimeouts() {
        val activity = LyricsIdleActivity()
        val old = activity.generation.value
        activity.press()
        val held = activity.generation.value
        assertFalse(activity.canHide(held))
        activity.release()
        assertFalse(activity.canHide(old))
        assertFalse(activity.canHide(held))
        assertTrue(activity.canHide(activity.generation.value))
    }

    @Test fun duplicateCancellationDoesNotExtendDeadline() {
        val activity = LyricsIdleActivity()
        activity.press()
        activity.release()
        val released = activity.generation.value
        activity.release()
        assertTrue(activity.canHide(released))
        activity.ping()
        assertFalse(activity.canHide(released))
    }
}
