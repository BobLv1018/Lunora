package com.lladlam.melox.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HyperOsSessionPlayerTest {
    @Test fun positionAndTransportUseTheActivePlayer() {
        val commands = mutableListOf<String>()
        var position = 730L
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader, arrayOf(Player::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> position
                "getMediaItemCount" -> 3
                "getCurrentMediaItemIndex" -> 1
                "hasNextMediaItem", "isCommandAvailable" -> true
                "play", "pause", "seekToPreviousMediaItem", "seekToNextMediaItem" -> {
                    commands += method.name
                    null
                }
                else -> error("Unexpected call: $method")
            }
        } as Player
        val session = HyperOsSessionPlayer(player)
        session.play()
        assertEquals(730L, session.currentPosition)
        position = 1_230L
        assertEquals(1_230L, session.currentPosition)
        session.pause()
        session.seekToPreviousMediaItem()
        session.seekToNextMediaItem()
        assertEquals(listOf("play", "pause", "seekToPreviousMediaItem", "seekToNextMediaItem"), commands)
    }

    @Test fun sessionReceivesPlaybackChangesAndCanDetach() {
        var registered: Player.Listener? = null
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader, arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addListener" -> registered = args[0] as Player.Listener
                "removeListener" -> {
                    // ForwardingPlayer removes an equal wrapper, not necessarily the same instance.
                    assertEquals(registered, args[0])
                    registered = null
                }
                else -> error("Unexpected call: $method")
            }
            null
        } as Player
        val session = HyperOsSessionPlayer(player)
        val received = mutableListOf<String>()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                received += "state=$playbackState"
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                received += "playing=$isPlaying"
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                received += "ready=$playWhenReady"
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                received += "item=$reason"
            }
        }
        session.addListener(listener)
        with(checkNotNull(registered)) {
            onPlaybackStateChanged(Player.STATE_READY)
            onIsPlayingChanged(true)
            onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            onIsPlayingChanged(false)
        }
        assertEquals(
            listOf(
                "state=${Player.STATE_READY}", "playing=true", "item=${Player.MEDIA_ITEM_TRANSITION_REASON_SEEK}",
                "ready=false", "playing=false",
            ),
            received,
        )
        session.removeListener(listener)
        assertNull(registered)
    }
}
