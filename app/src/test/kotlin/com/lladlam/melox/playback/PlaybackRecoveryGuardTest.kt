package com.lladlam.melox.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryGuardTest {
    private val guard = PlaybackRecoveryGuard()
    private val request = guard.start()
    private val failure = Exception("source error")

    @Test fun media3ErrorMayMoveToIdleAndResetPositionBeforeRecovery() {
        assertTrue(guard.accepts(request, true, true, failure, failure, true, false, false))
        assertFalse(guard.accepts(request, true, true, failure, Exception(), true, false, false))
        assertFalse(guard.accepts(request, true, true, failure, null, true, true, true))
    }

    @Test fun newTrackPauseOrSeekCancelsPendingWork() {
        assertFalse(guard.accepts(request, true, false, failure, failure, true, true, true))
        assertFalse(guard.accepts(request, false, true, failure, failure, true, true, true))
        guard.invalidate()
        assertFalse(guard.accepts(request, true, true, failure, failure, true, true, true))
    }

    @Test fun onlyTheLastAttemptMayPrepare() {
        val newer = guard.start()
        assertFalse(guard.accepts(request, true, true, failure, failure, true, true, true))
        assertTrue(guard.accepts(newer, true, true, failure, failure, true, true, true))
    }

    @Test fun stallRecoveryRequiresAnUnchangedStalledPlayer() {
        assertTrue(guard.accepts(request, true, true, null, null, false, true, true))
        assertFalse(guard.accepts(request, true, true, null, null, false, true, false))
        assertFalse(guard.accepts(request, true, true, null, null, false, false, true))
        assertFalse(guard.accepts(request, true, true, null, null, true, true, true))
        assertFalse(guard.accepts(request, true, true, null, failure, false, true, true))
    }
}
