package com.lladlam.melox.ui.tablet

import androidx.compose.ui.unit.IntSize
import com.lladlam.melox.ui.AppTab.*
import com.lladlam.melox.ui.layout.LunoraViewport
import com.lladlam.melox.ui.layout.PaneGap
import com.lladlam.melox.ui.settings.MeloXSplitChromePosition.*
import org.junit.Assert.*
import org.junit.Test

class TabletNavigationTest {
    @Test fun phoneOnlyOrUnavailableOrderStillHasContentFromSettings() {
        val all = listOf(Home, Library, History, Settings)
        for (order in listOf(listOf("Search", "Mine"), listOf("Cloud", "Settings"))) {
            assertEquals(listOf(Home, Library, Settings), tabletTabs(all, Settings, order, 0, false, emptySet()))
        }
        assertEquals(listOf(Library, Home, Settings),
            tabletTabs(all, Settings, listOf("Settings", "Library", "Search"), 2, false, emptySet()))
    }

    @Test fun phoneShortcutsDoNotConsumeRailDestinations() {
        val order = listOf("Search", "Home", "Mine", "History", "Library")
        val all = listOf(Home, Library, History, Cloud, Podcasts, Settings)
        assertEquals(listOf(Home, History, Library, Settings),
            tabletTabs(all, Home, order, 3, false, emptySet()))
        assertEquals(listOf(Home, History, Cloud, Settings),
            tabletTabs(all - Library, Cloud, order, 3, false, emptySet()))
    }

    @Test fun dockPreferencesAndActiveDestinationSurviveChangingToRail() {
        val all = listOf(Home, Library, History, Cloud, Podcasts, Settings)
        val order = listOf("Library", "Search", "Home", "Mine")
        assertEquals(listOf(Library, Home, Podcasts, Settings),
            tabletTabs(all, Podcasts, order, 0, false, emptySet()))
        val rail = tabletTabs(all, Home, order, 0, true, setOf("Cloud", "Podcasts"))
        assertEquals(listOf(Library, Home, History, Settings), rail)
        assertEquals(listOf(Library, Home, Settings),
            tabletTabs(all - Cloud, Cloud, order, 0, false, emptySet()))
        assertEquals(listOf(Library, Home, Settings),
            tabletTabs(all, Search, order, 0, false, emptySet()))
    }

    @Test fun singlePageTabletRailIsIndependentOfSplitPreferences() {
        fun window(width: Int, height: Int, gap: PaneGap? = null) =
            LunoraViewport(IntSize(2 * width, 2 * height), 2f, false, gap)
        assertEquals(BottomLeft, window(390, 820).navigationForWindow(null))
        assertEquals(BottomLeft, window(815, 390).navigationForWindow(null))
        assertEquals(Left, window(720, 600).navigationForWindow(null))
        assertEquals(Left, window(720, 1160).navigationForWindow(null))
        assertEquals(Left, window(800, 1160).navigationForWindow(null))
        assertEquals(Left, window(840, 520).navigationForWindow(null))
        assertEquals(Left, window(1260, 600).navigationForWindow(null))
        for (viewport in listOf(window(1280, 800), window(800, 1280),
            window(840, 520).copy(tabletDevice = true, multiWindow = true))) {
            assertTrue(viewport.singlePageTablet)
            assertFalse(viewport.splitAllowed)
        }
        assertTrue(window(1280, 800).copy(automotive = true).splitAllowed)
        assertEquals(Left, window(1280, 800).navigationForWindow(TopRight))
        assertEquals(Left, window(1280, 800).navigationForWindow(BottomLeft))
        assertEquals(Right, window(830, 600, PaneGap(670, 720)).navigationForWindow(null))
        assertEquals(Left, window(830, 600, PaneGap(910, 940)).navigationForWindow(null))
        assertEquals(BottomLeft, window(720, 700, PaneGap(700, 750)).navigationForWindow(null))
        assertEquals(BottomLeft, window(840, 700).copy(constrainedByFold = true).navigationForWindow(null))
    }
}
