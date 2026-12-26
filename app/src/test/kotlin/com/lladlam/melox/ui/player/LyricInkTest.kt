package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricInkTest {
    @Test fun descenderBelowWrappedLineRemainsInsideReveal() {
        val box = Rect(20f, 64f, 57f, 128f)
        val ink = lyricInkBounds(box, 119.5f, 1, -46, 36, 15)
        assertEquals(135.5f, ink.bottom, 0f)
        assertEquals(64f, ink.top, 0f)
    }

    @Test fun accentAndSideBearingsExpandWithoutMovingOrigin() {
        val box = Rect(10f, 60f, 30f, 100f)
        assertEquals(Rect(7f, 54f, 35f, 100f), lyricInkBounds(box, 90f, -2, -35, 24, 4))
    }

    @Test fun smallInkDoesNotShortenHighlight() {
        val box = Rect(0f, 0f, 40f, 55f)
        assertEquals(box, lyricInkBounds(box, 40f, 5, -33, 35, 8))
    }
}
