package com.lladlam.melox.ui.settings

import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.player.dockDestinations
import org.junit.Assert.*
import org.junit.Test

class DockTabOrderTest {
    @Test fun launchResolvesBeforeFirstFrame() {
        val local = listOf(AppTab.Home, AppTab.Library, AppTab.History, AppTab.Settings)
        assertEquals(AppTab.Library, launchTab(local, "Library", null))
        assertEquals(AppTab.History, launchTab(local, "Library", "History"))
        assertEquals(AppTab.Library, launchTab(local, "Library", "Explore"))
        assertEquals(AppTab.Home, launchTab(local, "Cloud", "Unknown"))
        assertEquals(AppTab.Search, launchTab(local, "Search", null))
        assertEquals(AppTab.Search, launchTab(local, "Home", "Search"))
        assertEquals(AppTab.Library, launchTab(local.drop(1), "Home", null))
        assertEquals(AppTab.Settings, launchTab(emptyList(), "Home", null))
    }

    @Test fun resizingTheDockKeepsMineAndPreservesTheOriginalOrder() {
        val allowed = defaultTabOrder.toSet()
        val original = listOf("Library", "History", "Mine", "Home", "Explore")
        assertEquals(listOf("Library", "Mine"), availableDockTabs(original, allowed, 2))
        assertEquals(listOf("Library", "History", "Mine", "Home"), availableDockTabs(original, allowed, 4))
        assertEquals(original, availableDockTabs(original, allowed, 5))
        assertEquals(listOf("Home", "Swipe", "Library", "History", "Mine"), availableDockTabs(defaultDockTabs, allowed, 5))
        assertEquals(defaultDockTabs, availableDockTabs(defaultDockTabs, allowed, 0))
    }

    @Test fun explicitDockCountFillsUnavailablePagesAcrossSources() {
        val stored = listOf("Cloud", "Explore", "History", "Mine")
        for (allowed in listOf(setOf("Home", "Library", "Swipe", "Settings"), setOf("Swipe", "Library", "History", "Settings"))) {
            for (count in 2..5) {
                val actual = availableDockTabs(stored, allowed, count)
                assertEquals(count, actual.distinct().size)
                assertEquals(count, actual.size)
                assertEquals("Mine", actual.last())
                assertTrue(actual.all { it in allowed || it == "Mine" || it == "Search" })
            }
        }
        assertEquals(stored, availableDockTabs(stored, defaultTabOrder.toSet(), 4))
    }

    @Test fun capsuleKeepsEveryDestinationAndCountsOverflowOnlyWhenNeeded() {
        val pages = AppTab.entries.filterNot { it == AppTab.Search }
        for (n in 2..6) {
            val rest = capsuleOverflow(pages, n)
            assertEquals(pages, pages.take(n - 1) + rest)
            assertTrue(AppTab.Settings in rest)
            assertTrue(capsuleOverflow(pages.take(n), n).isEmpty())
        }
        assertTrue(capsuleOverflow(pages, 0).isEmpty())
        assertTrue(capsuleOverflow(pages, 1).isEmpty())
        assertTrue(capsuleOverflow(pages, 999).isEmpty())
        assertEquals(6, normalizedTabCount(6, DOCK_TAB_LIMIT))
        assertEquals(0, normalizedTabCount(7, DOCK_TAB_LIMIT))
        assertEquals(6, normalizedTabCount(6, CAPSULE_TAB_LIMIT))
    }

    @Test fun legacyInvalidAndDuplicateValues() {
        for (v in listOf("", "Mine", "unknown,Mine")) assertEquals(defaultDockTabs, normalizedDockTabs(v))
        assertEquals(listOf("History", "Mine", "Home"), normalizedDockTabs("History,History,Mine,Unknown,Home"))
        assertEquals(listOf("Mine", "Search"), normalizedDockTabs("Mine,Search"))
    }

    @Test fun cannotLoseAccessToHiddenDestinations() {
        val pinned = normalizedDockTabs("History,Search,Explore,Settings,Home,Swipe")
        assertEquals(listOf("History", "Search", "Explore", "Settings", "Home", "Mine"), pinned)
        val destinations = dockDestinations(AppTab.entries, pinned)
        val fixed = AppTab.entries.filter { it.name in pinned }
        assertTrue(fixed.intersect(destinations.toSet()).isEmpty())
        assertEquals(AppTab.entries.toSet(), (fixed + destinations).toSet())
    }

    @Test fun sixButtonsAndStoredVisibilitySurviveServiceChanges() {
        val pages = listOf("Home", "Search", "Library", "History", "Explore", "Mine")
        val saved = normalizedDockTabs(pages.joinToString(","))
        assertEquals(pages, saved)
        for (available in listOf(setOf("Home", "Library", "Swipe", "Settings"),
            setOf("Swipe", "Library", "History", "Settings"), defaultTabOrder.toSet())) {
            val dock = availableDockTabs(saved, available, 6)
            assertEquals(6, dock.size)
            assertEquals(6, dock.toSet().size)
            assertEquals("Mine", dock.last())
            assertTrue(dock.all { it in available || it == "Mine" || it == "Search" })
        }
        assertEquals(pages, availableDockTabs(saved, defaultTabOrder.toSet(), 6))
        assertEquals(setOf("Cloud", "Search"), hiddenDockTabs("Cloud,Mine,Search,,unknown,Cloud"))
        assertTrue(hiddenDockTabs("").isEmpty())
    }

    @Test fun disabledDestinationsAreTemporarilyFiltered() {
        val order = listOf("Cloud", "Mine", "Explore")
        assertEquals(listOf("Home", "Mine"), availableDockTabs(order, setOf("Home", "Library")))
        assertEquals(listOf("Swipe", "Mine"), availableDockTabs(order, setOf("Library", "Swipe")))
        assertEquals(listOf("Search", "Mine"), availableDockTabs(order, emptySet()))
        assertEquals(order, availableDockTabs(order, setOf("Cloud", "Explore")))
    }

    @Test fun dockPreferencesDoNotMigrateIntoCapsule() {
        assertEquals(defaultTabOrder, normalizedTabOrder(""))
        val order = normalizedDockTabs("Settings,Search,Home,Mine")
        assertEquals(order, normalizedDockTabs(order.joinToString(",")))
        assertFalse(defaultTabOrder.contains("Mine"))
        assertFalse(defaultTabOrder.contains("Search"))
    }
}
