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
        assertTrue(layouts.all { it.controlsHeight >= 124.dp })
    }

    @Test fun portraitGeometryReservesLyricsAndControls() {
        for (w in listOf(240, 316, 386, 496)) for (h in listOf(448, 590, 620, 812, 950)) {
            for (scale in listOf(1f, 1.3f, 1.5f)) for (shell in MeloXPlayerShell.coverLayouts) {
                val layout = phoneCoverLayout(shell, w.dp, h.dp, 22.dp, 38.dp, scale)
                with(layout) {
                    assertTrue(edge > 0.dp)
                    assertTrue(controlsTop + controlsHeight <= h.dp)
                    assertTrue(headerTop >= 26.dp)
                    if (shell == MeloXPlayerShell.ImmersiveCover) {
                        assertTrue(x <= (-22).dp)
                        assertEquals((-38).dp, y)
                        assertTrue(headerTop + headerHeight + 36.dp <= controlsTop)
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
