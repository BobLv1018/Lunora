package com.lladlam.melox.ui

import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.settings.*
import org.junit.Assert.*
import org.junit.Test

class ServiceNavigationTest {
    @Test fun searchFollowsRenderedSlotsRatherThanTheCatalog() {
        val tabs = listOf(AppTab.Home, AppTab.Library, AppTab.Settings)
        val order = listOf("Home", "Library", "Search", "Mine")
        assertFalse(navigationHasSearch(true, false, tabs, order, 3))
        assertTrue(navigationHasSearch(true, false, tabs, order, 4))
        assertTrue(navigationHasSearch(true, false, tabs, defaultCloudTabs, 0))
        assertFalse(navigationHasSearch(true, false, tabs, defaultDockTabs, 0))
        assertTrue(navigationHasSearch(false, false, tabs, defaultDockTabs, 0))
        assertTrue(navigationHasSearch(true, true, tabs, defaultDockTabs, 0))
    }

    @Test fun searchRevealIsReversibleAndKeepsTypeAtNativeScale() {
        for (start in listOf(floatArrayOf(310f, 36f, 354f, 80f), floatArrayOf(16f, 38f, 268f, 82f))) {
            fun bounds(p: Float) = FloatArray(7).also {
                computeArcBelowMorphGeometry(start[0], start[1], start[2], start[3],
                    0f, 0f, 360f, 780f, 360f, 780f, p, it, headerReveal = true)
            }
            val frames = (0..100).map { bounds(it / 100f) }
            assertArrayEquals(start, frames.first().copyOf(4), .001f)
            assertArrayEquals(floatArrayOf(0f, 0f, 360f, 780f), frames.last().copyOf(4), .001f)
            for (i in 100 downTo 1) {
                assertArrayEquals(frames[i], bounds(i / 100f), .001f)
                assertEquals(1f, frames[i][4], .001f)
                assertTrue(frames[i][0] <= frames[i-1][0] && frames[i][3] >= frames[i-1][3])
            }
        }
    }

    @Test fun offerOnlyAfterChangingToASupportedService() {
        for (from in MusicSource.entries + null) {
            for (to in MusicSource.entries) for (style in BottomTabStyle.entries) {
                val offer = suggestedNavigation(from, to, style)
                if (from == to || (to != MusicSource.QQMusic && to != MusicSource.Netease)) {
                    assertNull(offer)
                } else {
                    val expected = if (to == MusicSource.QQMusic) BottomTabStyle.Docked else BottomTabStyle.Cloud
                    assertEquals(expected.takeUnless { it == style }, offer)
                }
            }
        }
    }

    @Test fun upgradingKeepsTheExistingQqDockAndCloudNeverOverwritesIt() {
        val qq = BottomTabStyle.parse("Docked")
        val cloud = BottomTabStyle.parse("Cloud")
        assertTrue(qq.isDock && cloud.isDock && !BottomTabStyle.Capsule.isDock)
        assertEquals("dock_tabs", qq.tabsKey)
        assertEquals("dock_tab_count", qq.countKey)
        assertNotEquals(qq.tabsKey, cloud.tabsKey)
        assertNotEquals(qq.countKey, cloud.countKey)
        assertEquals(listOf("Home", "Swipe", "Mine"), qq.defaults)
        assertEquals(listOf("Home", "Search", "Swipe", "Mine"), cloud.defaults)
        assertEquals(cloud.defaults, normalizedDockTabs("Mine,unknown", cloud.defaults))
        assertEquals(listOf("Search", "Library", "Mine"), normalizedDockTabs("Search,Library,Search", cloud.defaults))
    }

    @Test fun bothLayoutsFitWithoutDuplicateOrDeadTabs() {
        for (style in BottomTabStyle.entries.filter { it.isDock }) {
            for (limit in 2..6) {
                val all = AppTab.entries.map { it.name }.toSet() - "Search"
                val actual = availableDockTabs(style.defaults, all, limit)
                assertEquals(limit, actual.size)
                assertEquals(actual.size, actual.distinct().size)
                assertEquals("Mine", actual.last())
                val limited = availableDockTabs(actual, setOf("Library", "Settings"), limit)
                assertTrue(limited.all { it in setOf("Library", "Settings", "Mine", "Search") })
                assertEquals(1, limited.count { it == "Mine" })
            }
        }
    }
}
