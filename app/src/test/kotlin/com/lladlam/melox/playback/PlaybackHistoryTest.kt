package com.lladlam.melox.playback

import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.ui.settings.defaultTabOrder
import com.lladlam.melox.ui.settings.normalizedTabOrder
import org.junit.Assert.*
import org.junit.Test

class PlaybackHistoryTest {
    @Test fun upgradedLayoutsKeepCustomOrder() {
        val old = listOf("Explore", "Library", "Home", "Podcasts", "Cloud", "Downloads", "Settings")
        val next = normalizedTabOrder(old.joinToString(","))
        assertEquals(old, next - "History" - "Swipe")
        assertEquals(next.indexOf("Library") - 1, next.indexOf("Swipe"))
        assertEquals(next.indexOf("Library") + 1, next.indexOf("History"))
        assertEquals(defaultTabOrder, normalizedTabOrder(""))
    }

    @Test fun historyPlacementSurvivesReloadWithoutDuplicates() {
        val stored = "History,Library,History,Unavailable,Settings"
        val tabs = normalizedTabOrder(stored)
        assertEquals("History", tabs.first())
        assertEquals(defaultTabOrder.size, tabs.size)
        assertEquals(tabs, normalizedTabOrder(tabs.joinToString(",")))
    }

    @Test fun bucketsSeparateAccountsAndProvidersWithoutStoringAccountNames() {
        val qq = SourceId.fromBuiltIn(MusicSource.QQMusic)
        val ne = SourceId.fromBuiltIn(MusicSource.Netease)
        val a = historyBucket(qq, "listener-A")
        assertEquals(a, historyBucket(qq, "listener-A"))
        assertNotEquals(a, historyBucket(qq, "listener-B"))
        assertNotEquals(a, historyBucket(ne, "listener-A"))
        assertFalse(a.contains("listener"))
    }

    @Test fun localAndOnlineSongsWithTheSameResourceDoNotMatch() {
        val local = PlaybackTrackIdentity.decode("melox:local:123")
        assertNotNull(local)
        assertNotEquals(local, PlaybackTrackIdentity.decode("melox:qq_music:123"))
        assertNotEquals(local, PlaybackTrackIdentity.decode("123"))
        assertEquals("library/a+b", PlaybackTrackIdentity.decode("melox:local:library%2Fa%2Bb")?.value)
    }
}
