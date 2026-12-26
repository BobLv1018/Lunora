package com.lladlam.melox.ui.library

import com.lladlam.melox.ui.animation.TransitionCurve
import com.lladlam.melox.core.library.NeteaseLibraryCache
import com.lladlam.melox.core.music.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShelfLayoutTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun defaultLayoutShowsEveryEnabledSectionExactlyOnce() {
        val available = listOf("History","Downloads","Albums","Songs")
        assertEquals(listOf("Albums","History","Downloads","Songs"), shelfOrder(available,listOf("Albums")))
        assertEquals(available, shelfOrder(available, emptyList()))
        assertEquals(listOf("Songs","Albums","History","Downloads"),
            shelfOrder(available,listOf("Songs","Cloud","Albums","Songs")))
    }

    @Test fun reorderDoesNotDeleteHiddenOrOfflineSections() {
        val ids = listOf("Albums","Cloud","Songs")
        assertEquals(listOf("Cloud","Songs","Albums"),moveShelf(ids,"Albums","Songs"))
        assertEquals(listOf("Songs","Albums","Cloud"),moveShelf(ids,"Songs","Albums"))
        assertEquals(ids,moveShelf(ids,"Missing","Albums"))
        assertEquals(ids,moveShelf(ids,"Albums","Missing"))
    }

    @Test fun curvesHaveNoReversalsAndLandOnTheTarget() {
        assertEquals(TransitionCurve.Natural, TransitionCurve.parse("unknown"))
        for (curve in TransitionCurve.entries) {
            val easing = curve.easing ?: continue
            val values = (0..100).map { easing.transform(it/100f) }
            assertEquals(0f,values.first(),.00001f)
            assertEquals(1f,values.last(),.00001f)
            assertTrue(values.zipWithNext().all { it.second >= it.first })
        }
        assertEquals(.25f,TransitionCurve.Linear.easing!!.transform(.25f),.0001f)
    }

    @Test fun albumCacheIsAccountScopedAndAnEmptyRefreshClearsIt() = runBlocking {
        val cache = NeteaseLibraryCache(temp.newFolder())
        val album = MusicAlbumSummary(MusicResourceId(MusicSource.Netease,"42"), "专辑", "cover",
            listOf(MusicArtistRef(name = "歌手")))
        cache.saveShelf(12L, listOf(album))
        assertNull(cache.shelf(13L))
        assertEquals(listOf(album),cache.shelf(12L))
        cache.saveShelf(12L, emptyList())
        assertEquals(emptyList<MusicAlbumSummary>(),cache.shelf(12L))
    }
}
