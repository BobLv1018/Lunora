package com.lladlam.melox.ui.player

import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.settings.MeloXPlayerShell
import org.junit.Assert.*
import org.junit.Test

class PhoneCoverLayoutTest {
    @Test fun eachCoverHasDistinctGeometryAndAnAccessibleControlRow() {
        val layouts = MeloXPlayerShell.coverLayouts.map {
            phoneCoverLayout(it, 348.dp, 750.dp, 22.dp, 40.dp, 1f)
        }
        assertEquals(4, layouts.distinct().size)
        assertEquals(1, layouts.count { it.previewHeight > 0.dp })
        assertTrue(layouts.all { it.controlsHeight == MeloXNowPlayingControlsHeight.dp && !it.compactControls })
    }

    @Test fun switchingPortraitStylesKeepsAllFourControlRowsAtTheSameHeight() {
        for (h in listOf(448, 619, 620, 748, 920)) {
            val layouts = MeloXPlayerShell.coverLayouts.map {
                phoneCoverLayout(it, 331.dp, h.dp, 22.dp, 44.dp, 1.5f)
            }
            assertEquals(1, layouts.map { it.controlsTop }.distinct().size)
            assertTrue(layouts.all { it.compactControls == (h < 620) })
            assertTrue(layouts.all { it.controlsTop >= 190.dp })
        }
    }

    @Test fun lyricAnchorStaysAboveTheDockAndSmallWindowsUsePadding() {
        val layout = phoneCoverLayout(MeloXPlayerShell.ImmersiveCover, 331.dp, 748.dp, 22.dp, 44.dp, 1f)
        val viewport = 686.dp
        assertEquals(.25f, layout.stableLyricFocus(viewport, .25f)!!, .001f)
        val high = layout.stableLyricFocus(viewport, .8f)!!
        assertTrue(viewport * high + 63.dp <= layout.controlsTop - 62.dp)
        assertNull(layout.stableLyricFocus(490.dp, .25f))
        assertNull(layout.stableLyricFocus(0.dp, .25f))
    }

    @Test fun portraitGeometryReservesLyricsAndControls() {
        for (w in listOf(240, 316, 386, 496)) for (h in listOf(448, 590, 620, 812, 950)) {
            for (scale in listOf(1f, 1.3f, 1.5f)) for (shell in MeloXPlayerShell.coverLayouts) {
                val layout = phoneCoverLayout(shell, w.dp, h.dp, 22.dp, 38.dp, scale)
                with(layout) {
                    assertTrue(edge > 0.dp)
                    assertEquals(h.dp, controlsTop + controlsHeight)
                    val rows = if (compactControls) 52 + 14 + 70 + 22 + 42 + 3 + 42
                        else 52 + 19 + 82 + 31 + 42 + 3 + 50
                    assertTrue(controlsHeight >= rows.dp)
                    assertTrue(headerTop >= 26.dp)
                    if (shell == MeloXPlayerShell.ImmersiveCover) {
                        assertTrue(x <= (-22).dp)
                        assertEquals((-38).dp, y)
                        assertTrue(headerTop + headerHeight + 8.dp <= controlsTop)
                    } else if (shell == MeloXPlayerShell.AlbumCover) {
                        assertTrue(y >= 56.dp)
                        assertTrue(y + edge + 12.dp <= headerTop)
                        assertTrue(headerTop + headerHeight <= controlsTop)
                        assertTrue(x >= 0.dp && x + edge <= w.dp)
                    } else {
                        assertTrue(y >= headerTop + headerHeight)
                        assertTrue(y + edge + previewHeight <= controlsTop)
                    }
                }
            }
        }
    }
}
