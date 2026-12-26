package com.lladlam.melox.playback

import androidx.media3.common.Player
import com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge
import com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsTransportTest {
    @Test fun disabledOrRejectedCardsDoNotPollTheSystemOnEveryTick() {
        var attempts = 0
        var permission = true
        val access = LyricNotificationAccess { attempts++; permission }
        repeat(100) { assertFalse(access.allowed(false, it.toLong())) }
        assertEquals(0, attempts)
        assertTrue(access.allowed(true, 100))
        repeat(14_999) { assertTrue(access.allowed(true, 100L + it)) }
        assertEquals(1, attempts)
        permission = false
        assertFalse(access.allowed(true, 15_100))
        repeat(100) { assertFalse(access.allowed(true, 15_101L + it)) }
        assertEquals(2, attempts)
        permission = true
        access.invalidate()
        assertTrue(access.allowed(true, 15_400))
        access.unavailable(15_500)
        assertFalse(access.allowed(true, 15_501))
        assertEquals(3, attempts)
        assertTrue(access.allowed(true, 30_500))
        assertFalse(access.allowed(false, 30_501))
        assertTrue(access.allowed(true, 30_502))
        assertEquals(5, attempts)
    }

    @Test fun islandAndLyricsHaveIndependentNotificationChannels() {
        val normal = LyricNotificationAccess { true }
        val island = LyricNotificationAccess { false }
        assertFalse(island.allowed(true, 0))
        assertTrue(normal.allowed(true, 0))
        assertTrue(HyperOsFocusBridge.isXiaomi("XIAOMI"))
        assertTrue(HyperOsFocusBridge.isXiaomi("redmi"))
        assertTrue(HyperOsFocusBridge.isXiaomi("POCO"))
        assertFalse(HyperOsFocusBridge.isXiaomi("Google"))
    }

    @Test fun playPauseKeepTheSameSlotAndRepeatRequestsAreIdempotent() {
        assertEquals(Control.Play.key, Control.Pause.key)
        assertEquals(Control.Play.requestCode, Control.Pause.requestCode)
        assertTrue(Control.Play.icon != Control.Pause.icon)
        for (state in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            assertFalse(shouldApplyIslandPlayback(null, true, state))
            assertFalse(shouldApplyIslandPlayback(false, false, state))
            assertFalse(shouldApplyIslandPlayback(true, true, state))
            assertTrue(shouldApplyIslandPlayback(true, false, state))
            assertTrue(shouldApplyIslandPlayback(false, true, state))
        }
        for (state in listOf(Player.STATE_ENDED, Player.STATE_IDLE)) {
            assertTrue(shouldApplyIslandPlayback(true, true, state))
            assertFalse(shouldApplyIslandPlayback(false, true, state))
        }
    }

    @Test fun focusKeepsTransportAndChangesTheFavoriteAction() {
        for (playing in listOf(false, true)) for (liked in listOf(true, false)) {
            val controls = HyperOsFocusBridge.islandControls(playing, liked)
            assertEquals(listOf(Control.Previous, if (playing) Control.Pause else Control.Play,
                Control.Next, if (liked) Control.Unlike else Control.Like), controls)
            assertEquals(4, controls.map { it.key }.distinct().size)
            assertEquals(4, controls.map { it.requestCode }.distinct().size)
            assertTrue(controls.all { it.key.startsWith("miui.focus.action_") })
            assertEquals(MeloXPlaybackService.ACTION_NEXT, controls[2].command)
            assertEquals(HyperOsFocusBridge.ACTION_ISLAND_FAVORITE, controls.last().command)
            assertTrue(Control.Like.icon != Control.Unlike.icon)
            assertEquals(MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK, controls[1].command)
            assertEquals(MeloXPlaybackService.ACTION_PREVIOUS, controls.first().command)
        }
    }

    @Test fun manualSkipWrapsOnlyAtTheTailOfASeekableQueue() {
        assertTrue(canWrapManualNext(2, 1, hasNext = false, canSeek = true))
        assertTrue(canWrapManualNext(300, 299, hasNext = false, canSeek = true))
        assertFalse(canWrapManualNext(2, 0, hasNext = false, canSeek = true))
        assertFalse(canWrapManualNext(2, 1, hasNext = true, canSeek = true))
        assertFalse(canWrapManualNext(2, 1, hasNext = false, canSeek = false))
    }

    @Test fun emptyOrSingleItemQueuesKeepTheirOriginalCapabilities() {
        assertFalse(canWrapManualNext(0, -1, hasNext = false, canSeek = true))
        assertFalse(canWrapManualNext(1, 0, hasNext = false, canSeek = true))
        assertFalse(canWrapManualNext(5, -1, hasNext = false, canSeek = true))
    }
}
