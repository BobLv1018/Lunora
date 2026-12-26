package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class PlayerMenuTest {
    @Test fun lyricsButtonOpensDownward() {
        val result = placePlayerMenu(384f, 780f, Rect(330f, 50f, 360f, 80f), 318f, 484f, 7f)
        assertFalse(result.above)
        assertEquals(87f, result.edge, 0f)
        assertEquals(360f, result.left + result.width, 0f)
        assertEquals(345f, result.left + result.width * result.pivot, .1f)
    }
    @Test fun artworkButtonOpensUpward() {
        val result = placePlayerMenu(380f, 800f, Rect(330f, 460f, 360f, 490f), 318f, 484f, 7f)
        assertTrue(result.above)
        assertEquals(453f, result.edge, 0f)
        assertEquals(453f, result.height, 0f)
    }
    @Test fun tinyWindowsAndOffscreenAnchorsAreBounded() {
        for (w in listOf(0f, 240f, 400f, 900f)) for (h in listOf(0f, 52f, 244f, 700f)) {
            for (p in listOf(-80f, 0f, 220f, 760f)) {
                val menu = placePlayerMenu(w,h,Rect(p,p,p+30,p+30),318f,484f,7f)
                assertTrue(menu.pivot in 0f..1f)
                assertTrue(menu.left >= 0f && menu.left + menu.width <= w)
                assertTrue(menu.edge in 0f..h)
                assertTrue(if (menu.above) menu.edge >= menu.height else menu.edge + menu.height <= h)
            }
        }
    }
}
