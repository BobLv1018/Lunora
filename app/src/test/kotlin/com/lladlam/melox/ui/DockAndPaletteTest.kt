package com.lladlam.melox.ui

import com.lladlam.melox.ui.settings.*
import org.junit.Assert.*
import org.junit.Test

class DockAndPaletteTest {
    @Test fun noDuplicateInkInEitherDirection() {
        for (frame in (0..100) + (100 downTo 0)) {
            val p = frame / 100f
            assertEquals(0f, morphOriginInk(p) * meloXInlineDestinationAlpha(p), 0f)
        }
        assertEquals(1f, morphOriginInk(0f), 0f)
        assertEquals(1f, meloXInlineDestinationAlpha(1f), 0f)
    }

    @Test fun dockAndPageLandTogetherEvenWithStaleAnimationTime() {
        val limit = dockFrameLimit(54f, 54f, 810f)
        assertEquals(0f, dockPlayerProgress(true,false,true,false,.99f,true,limit), 0f)
        assertEquals(1f, dockFrameLimit(810f,54f,810f), 0f)
        assertEquals(1f, dockFrameLimit(54f,0f,810f), 0f)
        assertEquals(1f, dockFrameLimit(Float.NaN,54f,810f), 0f)
    }

    @Test fun slotsStayIndependentAndSettingsAlwaysReachable() {
        val pages = listOf("Home","Search","Library","History","Settings","Mine")
        for (mine in listOf(true,false)) for (more in listOf(true,false)) {
            val shown = dockButtonSlots(pages,mine,more)
            assertEquals(mine, "Mine" in shown)
            assertEquals(more, "More" in shown)
            assertTrue(shown.count { it != "More" } <= 6)
            assertTrue("Settings" in shown || "More" in shown)
            assertEquals(shown.distinct(), shown)
        }
        assertEquals(listOf("Home","Settings"), dockButtonSlots(listOf("Home","Mine"),false,false))
    }

    @Test fun moreIsAlwaysAnExtraSlot() {
        val order = normalizedDockTabs("Home,Library,History,Downloads,Explore,Search,Mine")
        for (n in 2..6) for (mine in listOf(false, true)) {
            val pages = availableDockTabs(order, defaultTabOrder.toSet(), n, mine)
            val slots = dockButtonSlots(pages, mine, true)
            assertEquals(n + 1, slots.size)
            assertEquals(pages, slots.dropLast(1))
            assertEquals("More", slots.last())
            assertEquals(mine, "Mine" in slots)
        }
        assertTrue(navigationHasSearch(true, false, AppTab.entries, order, 6, mine = false, more = true))
    }

    @Test fun fullDockReservesSettingsWithoutASeventhButton() {
        val pages = listOf("Home","Library","History","Downloads","Search","Mine")
        val slots = dockButtonSlots(pages, mine = true, more = false)
        assertEquals(listOf("Home","Library","History","Downloads","Settings","Mine"), slots)
        assertFalse(navigationHasSearch(true, false,
            listOf(AppTab.Home, AppTab.Library, AppTab.History, AppTab.Downloads, AppTab.Settings),
            pages, 6, mine = true, more = false))
        assertTrue("Search" in dockButtonSlots(pages, mine = false, more = false))
    }

    @Test fun hctPaletteRoundTrip() {
        val space = AccentSpace.HCT
        val seed = 0xffaa84d1.toInt()
        assertEquals(seed, space.rgb(space.point(seed)))
    }
}
