package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.settings.BottomTabStyle
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class DockedChromeTest {
    @Test fun providerIdsCannotStealEachOthersArtwork() {
        assertEquals(sharedPlayerArtworkKey("553"), sharedPlayerArtworkKey("melox:netease:553"))
        assertNotEquals(sharedPlayerArtworkKey("melox:qq_music:553"), sharedPlayerArtworkKey("553"))
        assertNotEquals(sharedPlayerArtworkKey("melox:local:553"), sharedPlayerArtworkKey("melox:qq_music:553"))
        assertNotEquals(sharedPlayerContainerKey("melox:local:553"), sharedPlayerContainerKey("553"))
    }

    @Test fun horizontalDockFlightExactlyRetracesEvenWithEqualSizedCovers() {
        val a = Rect(6f, 90f, 66f, 150f)
        for (b in listOf(Rect(432f, 10f, 652f, 230f), Rect(678f, 90f, 738f, 150f))) {
            assertEquals(a, dockArtworkBounds(a,b,Float.NaN))
            for (i in 0..100) {
                val p = i * .01f
                val f = dockArtworkBounds(a, b, p)
                val r = dockArtworkBounds(b, a, 1f - p)
                assertEquals(f.left, r.left, .001f)
                assertEquals(f.top, r.top, .001f)
                assertEquals(f.bottom, r.bottom, .001f)
                assertEquals(f.right, r.right, .001f)
            }
        }
    }

    @Test fun dockArtworkLiftsBeforeCrossingTextAndRetracesItsPath() {
        val full = Rect(70f, 105f, 290f, 325f)
        for (source in listOf(Rect(18f, 642f, 60f, 684f), Rect(36f, 490f, 120f, 574f))) {
            assertEquals(source, dockArtworkBounds(source, full, 0f))
            assertEquals(full, dockArtworkBounds(source, full, 1f))
            var previous = source
            for (frame in 1..100) {
                val p = frame / 100f
                val forward = dockArtworkBounds(source, full, p)
                val reverse = dockArtworkBounds(full, source, 1f - p)
                assertEquals(forward.top, reverse.top, .001f)
                assertEquals(forward.right, reverse.right, .001f)
                assertEquals(forward.width, forward.height, .001f)
                assertTrue(forward.center.y < previous.center.y)
                assertTrue(forward.width >= previous.width)
                previous = forward
            }
            val quarter = dockArtworkBounds(source, full, .25f)
            assertTrue(quarter.bottom < source.top)
        }
    }

    @Test fun actionsKeepOrderAndStayInTheCardAtEveryFrame() {
        for (width in listOf(288, 320, 360, 411, 600)) {
            for (frame in 0..100) {
                val p = frame / 100f
                val card = width.dp - 36.dp * p
                val keys = if (p > .68f) 0..4 else (0..4 step 2)
                val positions = keys.map { dockActionLeft(card, it, p).value }
                assertTrue(positions.first() >= 0f)
                assertTrue(positions.last() + 37f + 7f * p <= card.value)
                assertTrue(positions.zipWithNext().all { (left, right) -> right - left >= 24f })
            }
            assertEquals(width - 123f, dockActionLeft(width.dp, 0, 0f).value, .001f)
            assertEquals(16f, dockActionLeft(width.dp, 0, 1f).value, .001f)
            assertEquals(width / 2f - 22f, dockActionLeft(width.dp, 2, 1f).value, .001f)
        }
    }

    @Test fun dockArtNeverOvertakesTheTopOfTheMovingShell() {
        val destinations = listOf(Rect(70f, 105f, 290f, 325f), Rect(15f, 24f, 87f, 96f))
        val cards = listOf(
            636f to Rect(18f, 642f, 60f, 684f),
            478f to Rect(36f, 490f, 120f, 574f),
        )
        for ((top, cover) in cards) for (target in destinations) {
            for (i in 0..100) {
                val p = i / 100f
                val frame = dockArtworkBounds(cover, target, p)
                assertTrue("frame $i, $frame above shell", frame.top >= top * (1f - p))
            }
        }
    }

    @Test fun controlHandoffNeverReversesOrOvershoots() {
        val values = (0..100).map { dockHandoff.transform(it / 100f) }
        assertEquals(0f, values.first(), 0f)
        assertEquals(1f, values.last(), 0f)
        assertTrue(values.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(values.count { it > 0f && it < 1f } > 5)
    }

    @Test fun draggingUsesDistanceAndOnlyOneCaptionAtAHeldFrame() {
        assertEquals(0f, dockSeekFraction(Float.NaN), 0f)
        assertEquals(0f, dockSeekFraction(-.05f), 0f)
        for (step in 0..999) {
            val distance = step / 1000f
            val fraction = dockSeekFraction(distance)
            assertEquals(distance, MeloXPlayerAppleEasing.transform(fraction), .0002f)
            val caption = dockSwap.transform(fraction)
            assertTrue(caption == 0f || caption == 1f)
            assertEquals(1f, caption + (1f - caption), 0f)
        }
        assertTrue(dockSeekFraction(1f) < 1f)
    }

    @Test fun closingQueueReturnsToTheCardThatOpenedIt() {
        for (card in listOf(DockPanel.Closed, DockPanel.Player)) {
            val queue = card.openQueue()
            assertTrue(queue.isQueue)
            assertTrue(queue.isSheet)
            assertEquals(queue, queue.openQueue())
            assertEquals(card, queue.dismiss())
            assertEquals(card, queue.dismiss().openQueue().dismiss())
        }
    }

    @Test fun backFromExpandedQueueDismissesOneLayerAtATime() {
        val queue = DockPanel.Player.openQueue()
        assertFalse(queue.dismiss().isSheet)
        assertEquals(DockPanel.Player, queue.dismiss())
        assertEquals(DockPanel.Closed, queue.dismiss().dismiss())
        assertEquals(DockPanel.Queue, queue.dismiss().dismiss().openQueue())
    }

    @Test fun mineAndFreshTabsHaveNoQueueReturnTarget() {
        assertFalse(DockPanel.Mine.isQueue)
        assertTrue(DockPanel.Mine.isSheet)
        assertEquals(DockPanel.Mine, DockPanel.Mine.openQueue())
        assertEquals(DockPanel.Closed, DockPanel.Mine.dismiss())
        assertEquals(DockPanel.Closed, DockPanel.Closed.dismiss())
        assertFalse(DockPanel.Closed.isSheet)
    }

    @Test fun artworkHasRoomAboveAndBelowAtBothSizes() {
        for (short in listOf(false, true)) {
            val small = dockPlayerLayout(short, 0f)
            val large = dockPlayerLayout(short, 1f)
            assertEquals(if (short) 36f else 42f, small.cover.value, .001f)
            assertEquals(if (short) 5f else 6f, (small.headerHeight.value - small.cover.value) / 2f, .001f)
            assertEquals(if (short) 8f else 12f, (large.headerHeight.value - large.cover.value) / 2f, .001f)
            assertEquals(if (short) 97f else 104f, large.height.value - large.headerHeight.value, .001f)
            assertEquals(small, dockPlayerLayout(short, -.1f))
            assertEquals(large, dockPlayerLayout(short, 1.1f))
        }
    }

    @Test fun artworkStaysInsideTheCardThroughoutExpansionAndReversal() {
        for (short in listOf(false, true)) {
            val minInset = if (short) 5f else 6f
            for (step in 0..100) {
                val frame = dockPlayerLayout(short, step / 100f)
                val y = (frame.headerHeight.value - frame.cover.value) / 2f
                assertTrue(y >= minInset - .001f)
                assertTrue(y + frame.cover.value <= frame.headerHeight.value - minInset + .001f)
                assertTrue(frame.headerHeight <= frame.height)
                assertTrue(frame.cover.value > 0f)
            }
        }
    }

    @Test fun dockKeepsAVisibleBaseAtMaximumClarity() {
        for (dark in listOf(false, true)) {
            val values = (0..100).map { dockTintAlpha(it / 100f, dark) }
            assertTrue(values.first() in .30f.. .40f)
            assertTrue(values[50] in .50f.. .62f)
            assertTrue(values.last() in .74f.. .84f)
            assertTrue(values.zipWithNext().all { (left, right) -> left < right })
        }
    }

    @Test fun pinnedAndHiddenPagesAreNotRepeatedInMine() {
        val pages = AppTab.entries - AppTab.Search
        assertTrue(AppTab.Cloud in dockDestinations(pages))
        assertFalse(AppTab.Cloud in dockDestinations(pages, listOf("Cloud", "Mine")))
        assertFalse(AppTab.Cloud in dockDestinations(pages - AppTab.Cloud))
        val pinned = listOf("Library", "Search", "History", "Settings", "Explore", "Mine")
        val more = dockDestinations(pages, pinned, setOf("Cloud", "Podcasts"))
        assertEquals(listOf(AppTab.Home, AppTab.Swipe, AppTab.Downloads), more)
        assertFalse(needsDockSettingsButton(pinned, more))
    }

    @Test fun settingsIsReachableExactlyOnceEvenWhenMoreIsOff() {
        for (pinned in listOf(listOf("Home", "Mine"), listOf("Mine", "Settings"))) {
            for (visible in listOf(true, false)) {
                for (hidden in listOf(emptySet(), setOf("Settings"))) {
                    val more = if (visible) dockDestinations(AppTab.entries, pinned, hidden) else emptyList()
                    assertEquals(1, listOf("Settings" in pinned, AppTab.Settings in more,
                        needsDockSettingsButton(pinned, more)).count { it })
                }
            }
        }
    }

    @Test fun olderOrInvalidPreferencesKeepCapsule() {
        assertEquals(BottomTabStyle.Capsule, BottomTabStyle.parse(""))
        assertEquals(BottomTabStyle.Capsule, BottomTabStyle.parse("obsolete"))
        assertEquals(BottomTabStyle.Docked, BottomTabStyle.parse("Docked"))
    }

    @Test fun retainsEveryUnpinnedDestinationAndOffersUnpinnedSearch() {
        val online = dockDestinations(AppTab.entries)
        assertEquals(AppTab.entries.toSet() - setOf(AppTab.Home, AppTab.Swipe), online.toSet())
        assertEquals(online.size, online.distinct().size)
        val local = dockDestinations(listOf(AppTab.Home, AppTab.Library, AppTab.Settings, AppTab.History))
        assertEquals(listOf(AppTab.Library, AppTab.History, AppTab.Search, AppTab.Settings), local)
        assertEquals(listOf(AppTab.Search, AppTab.Settings), dockDestinations(listOf(AppTab.Settings)))
    }

    @Test fun displaysLongAndUnknownDurations() {
        assertEquals("00:00", dockTime(Long.MIN_VALUE))
        assertEquals("00:00", dockTime(999))
        assertEquals("04:28", dockTime(268000))
        assertEquals("61:02", dockTime(3662000))
    }
}
