package com.lladlam.melox.ui.player

import org.junit.Assert.*
import org.junit.Test

class PlayerGesturePolicyTest {
    @Test fun almostHorizontalAndAmbiguousDragsDoNotClaimTheWholeScreen() {
        assertFalse(canStartPlayerPull(183f, 19f))
        assertFalse(canStartPlayerPull(-24f, 26f))
        assertFalse(canStartPlayerPull(2f, -28f))
        assertFalse(canStartPlayerPull(0f, Float.NaN))
        assertTrue(canStartPlayerPull(-5f, 19f))
    }

    @Test fun initialVerticalOrDiagonalMotionNeverBecomesASkipOrTap() {
        for ((x, y) in listOf(1f to 12f, 8f to -8f, 10f to 9f)) {
            val swipe = ArtworkSwipe(10f, true)
            assertEquals(ArtworkSwipe.Owner.Other, swipe.update(x, y, false))
            assertEquals(ArtworkSwipe.Owner.Other, swipe.update(178f, 1f, false))
            assertEquals(ArtworkSwipe.Owner.Other, swipe.update(0f, 0f, false))
        }
    }

    @Test fun consumedOrCancelledDragIsTerminal() {
        val swipe = ArtworkSwipe(8f, true)
        assertEquals(ArtworkSwipe.Owner.Pending, swipe.update(2f, 1f, false))
        assertEquals(ArtworkSwipe.Owner.Artwork, swipe.update(22f, 4f, false))
        assertEquals(ArtworkSwipe.Owner.Other, swipe.update(25f, 8f, true))
        assertEquals(ArtworkSwipe.Owner.Other, swipe.update(50f, 1f, false))
    }

    @Test fun disabledOrInvalidSwipesCannotSkip() {
        assertEquals(ArtworkSwipe.Owner.Other, ArtworkSwipe(8f, false).update(190f, 1f, false))
        assertEquals(ArtworkSwipe.Owner.Other, ArtworkSwipe(8f, true).update(Float.NaN, 0f, false))
    }

    @Test fun upwardDriftFlickAndReversalKeepThePlayerOpen() {
        assertEquals(0f, dragCollapseProgress(0f, -300f, 1000f))
        assertEquals(.2f, dragCollapseProgress(.2f, Float.NaN, 1000f))
        assertEquals(.2f, dragCollapseProgress(.2f, 10f, 0f))
        val end = dragCollapseProgress(dragCollapseProgress(0f, 280f, 1000f), -400f, 1000f)
        assertEquals(0f, end)
        assertFalse(releaseClosesPlayer(end, 6000f, 3f))
        assertFalse(releaseClosesPlayer(.01f, 6000f, 3f))
        assertFalse(releaseClosesPlayer(.1f, -3500f, 3f))
        assertTrue(releaseClosesPlayer(.1f, 2600f, 3f))
        assertTrue(releaseClosesPlayer(.45f, 0f, 3f))
    }
}
